package main

import (
	"bytes"
	"encoding/binary"
	"fmt"
	"image/color"
	"log"
	"math"
	"net"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/hajimehoshi/ebiten/v2"
	"github.com/hajimehoshi/ebiten/v2/ebitenutil"
	"github.com/hajimehoshi/ebiten/v2/inpututil"
	"github.com/hajimehoshi/ebiten/v2/text/v2"
	"github.com/hajimehoshi/ebiten/v2/vector"
	"github.com/serifpersia/droidtablet-pc/internal/inject"
	"golang.org/x/image/font/gofont/goregular"
)

const (sw = 860; sh = 520)

var (
	bg      = color.RGBA{0x14, 0x0d, 0x1e, 0xff}
	panel   = color.RGBA{0x23, 0x15, 0x32, 0xff}
	border  = color.RGBA{0x4a, 0x2b, 0x66, 0xff}
	textCol = color.RGBA{0xff, 0xff, 0xff, 0xff}
	muted   = color.RGBA{0xc9, 0xa9, 0xe0, 0xff}
	accent  = color.RGBA{0xf4, 0x72, 0xb6, 0xff}
	btn     = color.RGBA{0x2e, 0x1b, 0x42, 0xff}
	good    = color.RGBA{0x86, 0xef, 0xac, 0xff}
	warn    = color.RGBA{0xfb, 0xbf, 0x24, 0xff}
	field   = color.RGBA{0x1b, 0x10, 0x28, 0xff}
)

type rect struct{ x, y, w, h float32 }
func (r rect) hit(mx, my int) bool { x, y := float32(mx), float32(my); return x >= r.x && x <= r.x+r.w && y >= r.y && y <= r.y+r.h }

type stats struct {
	pkts, pts atomic.Uint64
	lastX, lastY atomic.Uint32
	lastSrc atomic.Value
}
func storeFloat(a *atomic.Uint32, v float32) { a.Store(math.Float32bits(v)) }
func loadFloat(a *atomic.Uint32) float32     { return math.Float32frombits(a.Load()) }

type server struct {
	mu sync.Mutex
	conn *net.UDPConn
	running bool
	port int
	err string
	st stats
}
func (s *server) start(port int, inj inject.Injector) {
	s.mu.Lock(); defer s.mu.Unlock()
	if s.running { return }
	c, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4zero, Port: port})
	if err != nil { s.err = err.Error(); return }
	_ = c.SetReadBuffer(256 * 1024)
	s.conn, s.running, s.port, s.err = c, true, port, ""
	go s.loop(inj, c); go s.beacon(port)
}
func (s *server) stop() { s.mu.Lock(); defer s.mu.Unlock(); s.running = false; if s.conn != nil { _ = s.conn.Close(); s.conn = nil } }
func (s *server) isRunning() bool { s.mu.Lock(); defer s.mu.Unlock(); return s.running }
func (s *server) errText() string { s.mu.Lock(); defer s.mu.Unlock(); return s.err }
func parsePkt(buf []byte, n int) (typ byte, x, y float32, seq uint32, hasSeq bool, count int, ok bool) {
	if n < 2 { return }
	typ = buf[0]; count = int(buf[1])
	if typ < 0x01 || typ > 0x06 || count <= 0 || 2+count*8 > n { return }
	off := 2 + (count-1)*8
	x = math.Float32frombits(binary.BigEndian.Uint32(buf[off:]))
	y = math.Float32frombits(binary.BigEndian.Uint32(buf[off+4:]))
	if n >= off+12 { seq = binary.BigEndian.Uint32(buf[off+8:]); hasSeq = true }
	return typ, x, y, seq, hasSeq, count, true
}
func (s *server) loop(inj inject.Injector, c *net.UDPConn) {
	buf := make([]byte, 2048)
	var maxSeq uint32; var hasMax bool; var lastAccept time.Time
	var candX, candY float32; var have bool
	acceptSeq := func(seq uint32, hasSeq bool) bool {
		if !hasSeq { return true }
		if seq != 0 && hasMax && int32(seq-maxSeq) <= 0 && time.Since(lastAccept) <= time.Second { return false }
		maxSeq, hasMax = seq, true
		return true
	}
	consider := func(x, y float32, seq uint32, hasSeq bool, count int, src *net.UDPAddr) bool {
		if !acceptSeq(seq, hasSeq) { return false }
		lastAccept = time.Now()
		candX, candY, have = x, y, true
		s.st.pkts.Add(1); s.st.pts.Add(uint64(count)); storeFloat(&s.st.lastX, x); storeFloat(&s.st.lastY, y); s.st.lastSrc.Store(src.IP.String())
		return true
	}
	flush := func() { if have { inj.MoveNorm(candX, candY) } }
	handle := func(typ byte, x, y float32, seq uint32, hasSeq bool, count int, src *net.UDPAddr) {
		if typ >= 0x03 {
			if !acceptSeq(seq, hasSeq) { return }
			lastAccept = time.Now()
			s.st.pkts.Add(1); s.st.pts.Add(uint64(count))
			switch typ {
			case 0x03:
				inj.Button(1, true)
			case 0x04:
				inj.Button(1, false)
			case 0x05:
				inj.Button(2, true)
			case 0x06:
				inj.Button(2, false)
			}
			return
		}
		consider(x, y, seq, hasSeq, count, src)
	}
	for {
		have = false
		n, src, err := c.ReadFromUDP(buf)
		if err != nil {
			s.mu.Lock(); if s.conn == c && s.running { s.running = false; s.err = err.Error() }; s.mu.Unlock(); return
		}
		if typ, x, y, seq, hasSeq, count, ok := parsePkt(buf, n); ok { handle(typ, x, y, seq, hasSeq, count, src) }
		_ = c.SetReadDeadline(time.Now())
		for {
			n, src, err = c.ReadFromUDP(buf)
			if err != nil { break }
			if typ, x, y, seq, hasSeq, count, ok := parsePkt(buf, n); ok { handle(typ, x, y, seq, hasSeq, count, src) }
		}
		_ = c.SetReadDeadline(time.Time{})
		flush()
	}
}
func localIPs() []string {
	var out []string
	ifaces, err := net.Interfaces(); if err != nil { return out }
	for _, iface := range ifaces {
		addrs, _ := iface.Addrs()
		for _, a := range addrs {
			var ip net.IP
			switch v := a.(type) { case *net.IPNet: ip = v.IP; case *net.IPAddr: ip = v.IP }
			ip = ip.To4(); if ip == nil || ip.IsLoopback() { continue }
			out = append(out, ip.String())
		}
	}
	return out
}
func broadcasts() []string {
	set := map[string]bool{"255.255.255.255": true, "192.168.42.255": true}
	for _, ip := range localIPs() { parts := strings.Split(ip, "."); if len(parts) == 4 { set[parts[0]+"."+parts[1]+"."+parts[2]+".255"] = true } }
	out := make([]string, 0, len(set)); for k := range set { out = append(out, k) }; return out
}
func (s *server) beacon(port int) {
	name, _ := os.Hostname(); if name == "" { name = "pc" }
	msg := []byte(fmt.Sprintf("DROIDTABLET|%d|%s", port, name))
	c, err := net.ListenPacket("udp4", ":0"); if err != nil { return }; defer c.Close()
	for {
		s.mu.Lock(); run := s.running; s.mu.Unlock(); if !run { return }
		for _, b := range broadcasts() { if addr, err := net.ResolveUDPAddr("udp4", net.JoinHostPort(b, "33334")); err == nil { _, _ = c.WriteTo(msg, addr) } }
		time.Sleep(time.Second)
	}
}

type game struct {
	face text.Face
	inj inject.Injector
	injErr string
	srv server
	portText string
	focusPort bool
	status string
	lastPkt uint64
	lastAt time.Time
	pps float64
}
func loadFace(size float64) (text.Face, error) {
	src, err := text.NewGoTextFaceSource(bytes.NewReader(goregular.TTF)); if err != nil { return nil, err }
	return &text.GoTextFace{Source: src, Size: size}, nil
}
func (g *game) Layout(_, _ int) (int, int) { return sw, sh }
func (g *game) Update() error {
	for _, ch := range ebiten.AppendInputChars(nil) {
		if g.focusPort && ch >= '0' && ch <= '9' && len(g.portText) < 5 { g.portText += string(ch) }
	}
	if g.focusPort && inpututil.IsKeyJustPressed(ebiten.KeyBackspace) && len(g.portText) > 0 { g.portText = g.portText[:len(g.portText)-1] }
	if inpututil.IsMouseButtonJustPressed(ebiten.MouseButtonLeft) {
		x, y := ebiten.CursorPosition()
		portR := rect{260, 160, 120, 36}; startR := rect{400, 160, 120, 36}
		g.focusPort = portR.hit(x, y)
		if startR.hit(x, y) {
			if g.srv.isRunning() { g.srv.stop(); g.status = "Stopped" } else if g.inj == nil { g.status = g.injErr } else {
				port, err := strconv.Atoi(strings.TrimSpace(g.portText))
				if err != nil || port < 1 || port > 65535 { g.status = "Invalid port" } else {
					g.srv.start(port, g.inj); if e := g.srv.errText(); e != "" { g.status = e } else { g.status = fmt.Sprintf("Listening UDP :%d", port) }
				}
			}
		}
	}
	now := time.Now()
	if g.lastAt.IsZero() { g.lastAt = now; g.lastPkt = g.srv.st.pkts.Load() } else if dt := now.Sub(g.lastAt).Seconds(); dt >= 1 { p := g.srv.st.pkts.Load(); g.pps = float64(p-g.lastPkt) / dt; g.lastPkt = p; g.lastAt = now }
	return nil
}
func drawRect(dst *ebiten.Image, r rect, c color.Color) { vector.FillRect(dst, r.x, r.y, r.w, r.h, c, false); vector.StrokeRect(dst, r.x, r.y, r.w, r.h, 1, border, false) }
func (g *game) drawText(dst *ebiten.Image, s string, x, y float64, col color.Color) { op := &text.DrawOptions{}; op.GeoM.Translate(x, y); op.ColorScale.ScaleWithColor(col); text.Draw(dst, s, g.face, op) }
func (g *game) Draw(screen *ebiten.Image) {
	screen.Fill(bg)
	g.drawText(screen, "DroidTablet PC", 24, 20, accent)
	g.drawText(screen, "UDP receiver for DroidTablet (phone -> cursor)", 24, 48, muted)

	drawRect(screen, rect{24, 84, 812, 150}, panel)
	g.drawText(screen, "Best: USB HID (rooted phone, USB cable) - no PC app needed.", 44, 104, good)
	g.drawText(screen, "Alt: UDP over USB tethering (USB cable) - low latency, no root.", 44, 128, textCol)
	g.drawText(screen, "Alt: UDP over Wi-Fi/LAN - wireless, needs stable network.", 44, 150, muted)

	g.drawText(screen, "Port", 44, 186, muted)
	portR := rect{260, 178, 120, 36}; drawRect(screen, portR, field)
	if g.focusPort { vector.StrokeRect(screen, portR.x, portR.y, portR.w, portR.h, 2, accent, false) }
	g.drawText(screen, g.portText, 270, 186, textCol)
	startR := rect{400, 178, 120, 36}; drawRect(screen, startR, accent)
	label := "Start"; if g.srv.isRunning() { label = "Stop" }
	g.drawText(screen, label, 440, 186, textCol)
	injName := g.injErr; injCol := warn; if g.inj != nil { injName = g.inj.Name(); injCol = good }
	g.drawText(screen, "Injector: "+injName, 540, 186, injCol)

	drawRect(screen, rect{24, 250, 812, 236}, panel)
	g.drawText(screen, "Status", 44, 272, muted)
	st := g.status; if st == "" { st = "Idle" }; g.drawText(screen, st, 260, 272, textCol)
	ips := localIPs(); g.drawText(screen, "PC IPs: "+strings.Join(ips, ", "), 44, 304, textCol)
	g.drawText(screen, "Beacon: DROIDTABLET on UDP :33334 (phone auto-discovers)", 44, 332, muted)
	src, _ := g.srv.st.lastSrc.Load().(string)
	if src == "" { src = "-" }
	g.drawText(screen, "Last source: "+src, 44, 364, textCol)
	g.drawText(screen, fmt.Sprintf("Rate: %.1f Hz", g.pps), 44, 396, textCol)
	g.drawText(screen, fmt.Sprintf("X: %.4f    Y: %.4f", loadFloat(&g.srv.st.lastX), loadFloat(&g.srv.st.lastY)), 44, 428, textCol)
	g.drawText(screen, "USB tethering tip: enable tethering, then use this PC's 192.168.42.x IP.", 44, 460, muted)

	ebitenutil.DebugPrint(screen, "")
}

func main() {
	face, err := loadFace(18); if err != nil { log.Fatal(err) }
	inj, err := inject.New()
	g := &game{face: face, inj: inj, portText: "3333", status: "Ready"}
	if err != nil { g.injErr = err.Error(); g.status = "Injector unavailable: " + err.Error() }
	ebiten.SetWindowSize(sw, sh); ebiten.SetWindowTitle("DroidTablet PC"); ebiten.SetWindowResizingMode(ebiten.WindowResizingModeDisabled)
	if err := ebiten.RunGame(g); err != nil { log.Fatal(err) }
}