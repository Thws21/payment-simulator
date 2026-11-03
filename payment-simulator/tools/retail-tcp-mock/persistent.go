package main

import (
	"fmt"
	"github.com/nqd2/igo8583/message"
	"github.com/nqd2/igo8583/packager"
	"io"
	"net"
	"sync"
	"time"
)

func validScenario(s string) bool {
	switch s {
	case "normal", "silent", "late", "wrong-correlation", "duplicate", "conflict", "malformed", "disconnect", "reorder", "balance-zero", "balance-malformed", "balance-overflow", "balance-negative", "balance-missing", "balance-currency":
		return true
	}
	return false
}

// Reader tiếp tục nhận request trong khi response chờ; writer khóa theo cả frame.
func servePersistentNapas(conn net.Conn, codec *packager.Codec, code string, delay time.Duration, scenario string, trace *connectionTrace) error {
	var writer sync.Mutex
	var pending sync.WaitGroup
	done := make(chan struct{})
	defer func() { close(done); pending.Wait() }()
	sequence := 0
	write := func(response *message.Message) error {
		frame, err := codec.Pack(response)
		if err != nil {
			return fmt.Errorf("encode")
		}
		writer.Lock()
		defer writer.Unlock()
		if err := conn.SetWriteDeadline(time.Now().Add(3 * time.Second)); err != nil {
			return err
		}
		remaining := frame
		for len(remaining) > 0 {
			n, err := conn.Write(remaining)
			if err != nil {
				return err
			}
			if n == 0 {
				return io.ErrShortWrite
			}
			remaining = remaining[n:]
		}
		trace.message("TX", frame, response)
		return nil
	}
	for {
		request, err := readMockRequest(conn, codec, 36, 9999, true, trace)
		if err != nil {
			return err
		}
		var response *message.Message
		if trace != nil && trace.profile == "acq-iso-lab-v1" {
			response, err = acqLabResponse(request, code, scenario)
		} else {
			response, err = napasResponse(request, code)
		}
		if err != nil {
			return trace.failure("VALIDATE_REQUEST", err)
		}
		sequence++
		if scenario == "disconnect" {
			return nil
		}
		if scenario == "silent" {
			continue
		}
		if scenario == "malformed" {
			writer.Lock()
			_, err = conn.Write([]byte("0000"))
			writer.Unlock()
			return err
		}
		wait := delay
		if scenario == "late" && wait == 0 {
			wait = 4 * time.Second
		}
		if scenario == "reorder" && sequence%2 == 1 {
			wait += 500 * time.Millisecond
		}
		if scenario == "wrong-correlation" {
			response.Set(37, "999999999999")
		}
		pending.Add(1)
		go func(request, response *message.Message, wait time.Duration) {
			defer pending.Done()
			timer := time.NewTimer(wait)
			defer timer.Stop()
			select {
			case <-done:
				return
			case <-timer.C:
			}
			if err := write(response); err != nil {
				conn.Close()
				return
			}
			if scenario == "duplicate" {
				if write(response) != nil {
					conn.Close()
				}
			}
			if scenario == "conflict" {
				otherCode := "05"
				if code == "05" {
					otherCode = "00"
				}
				var other *message.Message
				if trace != nil && trace.profile == "acq-iso-lab-v1" {
					other, err = acqLabResponse(request, otherCode, scenario)
				} else {
					other, err = napasResponse(request, otherCode)
				}
				if err != nil || write(other) != nil {
					conn.Close()
				}
			}
		}(request, response, wait)
	}
}
