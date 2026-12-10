// Package awg — мост AmneziaWG (amneziawg-go) в Android: VpnService отдаёт tun-fd,
// дальше пакеты обрабатывает userspace-стек WireGuard с обфускацией Amnezia.
package awg

import (
	"fmt"
	"os"
	"strconv"
	"strings"
	"sync"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
)

var (
	mu  sync.Mutex
	dev *device.Device
)

// Start поднимает устройство поверх tun-fd. ipc — uapi-скрипт (private_key, endpoint, allowed_ip,
// jc/jmin/jmax/s1/s2/h1..h4 ...). Пустая строка — успех, иначе текст ошибки.
func Start(fd int, mtu int, ipc string) string {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()

	file := os.NewFile(uintptr(fd), "tun")
	if file == nil {
		return "tun: не удалось открыть fd"
	}
	d := device.NewDevice(newFdTun(file, mtu), conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, "(AWG) "))
	if err := d.IpcSet(ipc); err != nil {
		d.Close()
		return fmt.Sprintf("config: %v", err)
	}
	if err := d.Up(); err != nil {
		d.Close()
		return fmt.Sprintf("up: %v", err)
	}
	dev = d
	return ""
}

// Stats отдаёт накопленные байты peer'а как "rx\ttx" (пусто — устройство не поднято).
func Stats() string {
	mu.Lock()
	defer mu.Unlock()
	if dev == nil {
		return ""
	}
	dump, err := dev.IpcGet()
	if err != nil {
		return ""
	}
	var rx, tx uint64
	for _, line := range strings.Split(dump, "\n") {
		if v, ok := strings.CutPrefix(line, "rx_bytes="); ok {
			if n, err := strconv.ParseUint(v, 10, 64); err == nil {
				rx += n
			}
		}
		if v, ok := strings.CutPrefix(line, "tx_bytes="); ok {
			if n, err := strconv.ParseUint(v, 10, 64); err == nil {
				tx += n
			}
		}
	}
	return strconv.FormatUint(rx, 10) + "\t" + strconv.FormatUint(tx, 10)
}

// Stop гасит устройство и закрывает tun.
func Stop() {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()
}

func stopLocked() {
	if dev != nil {
		dev.Close()
		dev = nil
	}
}

// fdTun — минимальный tun.Device поверх готового fd от VpnService.
// Штатный tun.CreateTUNFromFile делает ioctl TUNGETIFF/TUNSETOFFLOAD, а на Android
// tun принадлежит системе и ioctl возвращает EPERM; адреса, маршруты и MTU уже
// настроены через VpnService.Builder, поэтому остаётся только читать и писать пакеты.
type fdTun struct {
	file   *os.File
	mtu    int
	events chan tun.Event
	once   sync.Once
}

func newFdTun(file *os.File, mtu int) tun.Device {
	return &fdTun{file: file, mtu: mtu, events: make(chan tun.Event, 1)}
}

func (t *fdTun) File() *os.File { return t.file }

func (t *fdTun) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	n, err := t.file.Read(bufs[0][offset:])
	if err != nil {
		return 0, err
	}
	sizes[0] = n
	return 1, nil
}

func (t *fdTun) Write(bufs [][]byte, offset int) (int, error) {
	for i, buf := range bufs {
		if _, err := t.file.Write(buf[offset:]); err != nil {
			return i, err
		}
	}
	return len(bufs), nil
}

func (t *fdTun) MTU() (int, error)     { return t.mtu, nil }
func (t *fdTun) Name() (string, error) { return "xbar-awg", nil }

func (t *fdTun) Events() <-chan tun.Event { return t.events }

func (t *fdTun) Close() error {
	t.once.Do(func() {
		close(t.events)
		t.file.Close()
	})
	return nil
}

func (t *fdTun) BatchSize() int { return 1 }
