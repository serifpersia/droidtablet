package main

import (
	"encoding/binary"
	"math"
	"testing"
)

func pkt(points [][2]float32, seq *uint32) []byte {
	n := 2 + len(points)*8
	if seq != nil {
		n += 4
	}
	b := make([]byte, n)
	b[0], b[1] = 0x01, byte(len(points))
	for i, p := range points {
		binary.BigEndian.PutUint32(b[2+i*8:], math.Float32bits(p[0]))
		binary.BigEndian.PutUint32(b[6+i*8:], math.Float32bits(p[1]))
	}
	if seq != nil {
		binary.BigEndian.PutUint32(b[n-4:], *seq)
	}
	return b
}

func TestParsePkt(t *testing.T) {
	b := pkt([][2]float32{{0.25, 0.75}}, nil)
	typ, x, y, _, hasSeq, count, ok := parsePkt(b, len(b))
	if !ok || typ != 0x01 || hasSeq || count != 1 || x != 0.25 || y != 0.75 {
		t.Fatalf("v1: ok=%v typ=%d hasSeq=%v count=%d x=%v y=%v", ok, typ, hasSeq, count, x, y)
	}
	s42 := uint32(42)
	b = pkt([][2]float32{{0.5, 0.5}}, &s42)
	typ, x, y, seq, hasSeq, _, ok := parsePkt(b, len(b))
	if !ok || typ != 0x01 || !hasSeq || seq != 42 || x != 0.5 || y != 0.5 {
		t.Fatalf("v2: ok=%v typ=%d hasSeq=%v seq=%d x=%v y=%v", ok, typ, hasSeq, seq, x, y)
	}
	s7 := uint32(7)
	b = pkt([][2]float32{{0, 0}, {1, 1}}, &s7)
	typ, x, y, seq, _, count, ok = parsePkt(b, len(b))
	if !ok || typ != 0x01 || count != 2 || x != 1 || y != 1 || seq != 7 {
		t.Fatalf("batch: ok=%v typ=%d count=%d x=%v y=%v seq=%d", ok, typ, count, x, y, seq)
	}
	b = pkt([][2]float32{{0.3, 0.4}}, &s42)
	b[0] = 0x05
	typ, x, y, seq, hasSeq, _, ok = parsePkt(b, len(b))
	if !ok || typ != 0x05 || !hasSeq || seq != 42 || x != 0.3 || y != 0.4 {
		t.Fatalf("click: ok=%v typ=%d hasSeq=%v seq=%d x=%v y=%v", ok, typ, hasSeq, seq, x, y)
	}
	if _, _, _, _, _, _, ok := parsePkt(b, 5); ok {
		t.Fatal("short packet accepted")
	}
	bad := pkt([][2]float32{{0, 0}}, nil)
	bad[0] = 0x09
	if _, _, _, _, _, _, ok := parsePkt(bad, len(bad)); ok {
		t.Fatal("bad type accepted")
	}
}
