package inject

type Injector interface {
	MoveNorm(x, y float32)
	Button(button int, down bool)
	Close() error
	Name() string
}
