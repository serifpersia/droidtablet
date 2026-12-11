//go:build linux

package inject

import (
	"encoding/binary"
	"errors"
	"os"
	"syscall"
	"unsafe"
)

const (
	uinputMaxNameSize = 80
	busUSB            = 0x03
	evSyn             = 0x00
	evKey             = 0x01
	evAbs             = 0x03
	synReport         = 0
	btnLeft           = 0x110
	btnRight          = 0x111
	absX              = 0x00
	absY              = 0x01
	uinputIoctlBase   = 'U'
	uiDevCreate       = 0x01
	uiDevDestroy      = 0x02
	uiSetEvbit        = 0x64
	uiSetKeybit       = 0x65
	uiSetAbsbit       = 0x67
	uiAbsSetup        = 0x04
)

type uinputUserDev struct {
	Name       [uinputMaxNameSize]byte
	ID         inputID
	FFEffects  uint32
	Absmax     [64]int32
	Absmin     [64]int32
	Absfuzz    [64]int32
	Absflat    [64]int32
}

type inputID struct {
	Bustype uint16
	Vendor  uint16
	Product uint16
	Version uint16
}

type inputEvent struct {
	Time  syscall.Timeval
	Type  uint16
	Code  uint16
	Value int32
}

type uinputAbsSetup struct {
	Code  uint16
	_     uint16
	Abs   absInfo
}

type absInfo struct {
	Value      int32
	Minimum    int32
	Maximum    int32
	Fuzz       int32
	Flat       int32
	Resolution int32
}

type LinuxInjector struct{ f *os.File }

func ioctl(fd uintptr, req uintptr, arg uintptr) error {
	_, _, errno := syscall.Syscall(syscall.SYS_IOCTL, fd, req, arg)
	if errno != 0 {
		return errno
	}
	return nil
}

func ioc(dir, typ, nr, size uintptr) uintptr {
	return (dir << 30) | (size << 16) | (typ << 8) | nr
}
func io(typ, nr uintptr) uintptr    { return ioc(0, typ, nr, 0) }
func iow(typ, nr, size uintptr) uintptr { return ioc(1, typ, nr, size) }

func New() (*LinuxInjector, error) {
	f, err := os.OpenFile("/dev/uinput", os.O_WRONLY|syscall.O_NONBLOCK, 0)
	if err != nil {
		return nil, err
	}
	fd := f.Fd()
	for _, e := range []struct{ req, val uintptr }{
		{iow(uinputIoctlBase, uiSetEvbit, 4), evKey},
		{iow(uinputIoctlBase, uiSetEvbit, 4), evAbs},
		{iow(uinputIoctlBase, uiSetKeybit, 4), btnLeft},
		{iow(uinputIoctlBase, uiSetKeybit, 4), btnRight},
		{iow(uinputIoctlBase, uiSetAbsbit, 4), absX},
		{iow(uinputIoctlBase, uiSetAbsbit, 4), absY},
	} {
		if err := ioctl(fd, e.req, e.val); err != nil {
			f.Close()
			return nil, err
		}
	}
	setupX := uinputAbsSetup{Code: absX, Abs: absInfo{Minimum: 0, Maximum: 32767}}
	setupY := uinputAbsSetup{Code: absY, Abs: absInfo{Minimum: 0, Maximum: 32767}}
	for _, s := range []uinputAbsSetup{setupX, setupY} {
		if err := ioctl(fd, iow(uinputIoctlBase, uiAbsSetup, unsafe.Sizeof(s)), uintptr(unsafe.Pointer(&s))); err != nil {
			f.Close()
			return nil, err
		}
	}
	var dev uinputUserDev
	copy(dev.Name[:], []byte("DroidTablet"))
	dev.ID = inputID{Bustype: busUSB, Vendor: 0x1234, Product: 0x5678, Version: 1}
	if err := binary.Write(f, binary.LittleEndian, &dev); err != nil {
		f.Close()
		return nil, err
	}
	if err := ioctl(fd, io(uinputIoctlBase, uiDevCreate), 0); err != nil {
		f.Close()
		return nil, err
	}
	return &LinuxInjector{f: f}, nil
}

func (l *LinuxInjector) Name() string { return "Linux uinput" }

func (l *LinuxInjector) MoveNorm(x, y float32) {
	if x < 0 { x = 0 } else if x > 1 { x = 1 }
	if y < 0 { y = 0 } else if y > 1 { y = 1 }
	stride := int(unsafe.Sizeof(inputEvent{}))
	tv := int(unsafe.Sizeof(syscall.Timeval{}))
	var buf [3 * unsafe.Sizeof(inputEvent{})]byte
	b := buf[:]
	put := func(i int, typ, code uint16, value int32) {
		o := i * stride
		binary.LittleEndian.PutUint16(b[o+tv:], typ)
		binary.LittleEndian.PutUint16(b[o+tv+2:], code)
		binary.LittleEndian.PutUint32(b[o+tv+4:], uint32(value))
	}
	put(0, evAbs, absX, int32(x*32767))
	put(1, evAbs, absY, int32(y*32767))
	put(2, evSyn, synReport, 0)
	_, _ = l.f.Write(b)
}

func (l *LinuxInjector) Button(button int, down bool) {
	var code uint16
	switch button {
	case 1:
		code = btnLeft
	case 2:
		code = btnRight
	default:
		return
	}
	value := int32(0)
	if down {
		value = 1
	}
	ev := inputEvent{Type: evKey, Code: code, Value: value}
	_ = binary.Write(l.f, binary.LittleEndian, &ev)
	syn := inputEvent{Type: evSyn, Code: synReport, Value: 0}
	_ = binary.Write(l.f, binary.LittleEndian, &syn)
}

func (l *LinuxInjector) Close() error {
	if l.f == nil { return errors.New("closed") }
	_ = ioctl(l.f.Fd(), io(uinputIoctlBase, uiDevDestroy), 0)
	err := l.f.Close()
	l.f = nil
	return err
}
