//go:build windows

package inject

import (
	"syscall"
	"unsafe"
)

var (
	user32   = syscall.NewLazyDLL("user32.dll")
	winmm    = syscall.NewLazyDLL("winmm.dll")
	kernel32 = syscall.NewLazyDLL("kernel32.dll")
	procSend = user32.NewProc("SendInput")
	procTime = winmm.NewProc("timeBeginPeriod")
	procPri  = kernel32.NewProc("SetPriorityClass")
	procTPri = kernel32.NewProc("SetThreadPriority")
	procCurP = kernel32.NewProc("GetCurrentProcess")
	procCurT = kernel32.NewProc("GetCurrentThread")
)

const (
	inputMouse           = 0
	mouseeventfMove      = 0x0001
	mouseeventfLeftDown  = 0x0002
	mouseeventfLeftUp    = 0x0004
	mouseeventfRightDown = 0x0008
	mouseeventfRightUp   = 0x0010
	mouseeventfAbsolute  = 0x8000
	highPriorityClass    = 0x00000080
	threadPriorityHighest = 2
)

type mouseInput struct {
	dx        int32
	dy        int32
	mouseData uint32
	dwFlags   uint32
	time      uint32
	extra     uintptr
}

type input struct {
	typ uint32
	_   uint32
	mi  mouseInput
}

type WindowsInjector struct{}

func New() (*WindowsInjector, error) {
	procTime.Call(1)
	hProc, _, _ := procCurP.Call()
	procPri.Call(hProc, uintptr(highPriorityClass))
	hThread, _, _ := procCurT.Call()
	procTPri.Call(hThread, uintptr(threadPriorityHighest))
	return &WindowsInjector{}, nil
}

func (w *WindowsInjector) Name() string { return "Windows SendInput" }

func (w *WindowsInjector) MoveNorm(x, y float32) {
	if x < 0 {
		x = 0
	} else if x > 1 {
		x = 1
	}
	if y < 0 {
		y = 0
	} else if y > 1 {
		y = 1
	}
	var in input
	in.typ = inputMouse
	in.mi.dx = int32(x * 65535)
	in.mi.dy = int32(y * 65535)
	in.mi.dwFlags = mouseeventfMove | mouseeventfAbsolute
	procSend.Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in))
}

func (w *WindowsInjector) Button(button int, down bool) {
	var flags uint32
	switch {
	case button == 1 && down:
		flags = mouseeventfLeftDown
	case button == 1:
		flags = mouseeventfLeftUp
	case button == 2 && down:
		flags = mouseeventfRightDown
	case button == 2:
		flags = mouseeventfRightUp
	default:
		return
	}
	var in input
	in.typ = inputMouse
	in.mi.dwFlags = flags
	procSend.Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in))
}

func (w *WindowsInjector) Close() error { return nil }
