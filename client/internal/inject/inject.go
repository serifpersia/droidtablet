package inject

type Injector interface {
	MoveNorm(x, y float32)
	Close() error
	Name() string
}
