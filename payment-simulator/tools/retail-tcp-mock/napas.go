package main

import (
	"fmt"
	"github.com/nqd2/igo8583/message"
	"github.com/nqd2/igo8583/packager"
	"io"
	"net"
	"strconv"
	"strings"
	"time"
)

// Mock SW/ISS riêng cho nhánh thẻ từ/VND/NO_PIN. Không hạch toán hoặc xác minh PIN.
func serveNapas(conn net.Conn, codec *packager.Codec, code string, delay time.Duration, trace *connectionTrace) error {
	if err := conn.SetDeadline(time.Now().Add(10*time.Second + delay)); err != nil {
		return trace.failure("SET_DEADLINE", err)
	}
	request, err := readMockRequest(conn, codec, 36, 9999, true, trace)
	if err != nil {
		return err
	}
	response, err := napasResponse(request, code)
	if err != nil {
		return trace.failure("VALIDATE_REQUEST", err)
	}
	wire, err := codec.Pack(response)
	if err != nil {
		return trace.failure("ENCODE", fmt.Errorf("encode failed"))
	}
	time.Sleep(delay)
	responseFrame := wire
	for len(wire) > 0 {
		n, err := conn.Write(wire)
		if err != nil {
			return trace.failure("WRITE_RESPONSE", err)
		}
		if n == 0 {
			return trace.failure("WRITE_RESPONSE", io.ErrShortWrite)
		}
		wire = wire[n:]
	}
	trace.message("TX", responseFrame, response)
	return nil
}

func napasResponse(request *message.Message, code string) (*message.Message, error) {
	required := []int{2, 3, 4, 7, 11, 12, 13, 14, 18, 22, 25, 32, 35, 37, 41, 42, 43, 49}
	if request.GetMTI() != "0200" {
		return nil, fmt.Errorf("mti")
	}
	allowed := map[int]bool{0: true}
	for _, n := range required {
		allowed[n] = true
		if !request.HasField(n) {
			return nil, fmt.Errorf("missing field %d", n)
		}
	}
	for n := range request.Fields() {
		if !allowed[n] {
			return nil, fmt.Errorf("unexpected field %d", n)
		}
	}
	for n, want := range map[int]string{3: "000000", 22: "022", 25: "00", 49: "704"} {
		v, _ := request.GetString(n)
		if v != want {
			return nil, fmt.Errorf("branch")
		}
	}
	pan, _ := request.GetString(2)
	expiry, _ := request.GetString(14)
	track, _ := request.GetString(35)
	if !strings.HasPrefix(pan, "999999") || !strings.HasPrefix(track, pan+"="+expiry) {
		return nil, fmt.Errorf("card")
	}
	response := message.New()
	response.SetMTI("0210")
	for _, n := range []int{2, 3, 4, 7, 11, 12, 13, 18, 32, 37, 41, 49} {
		v, _ := request.GetString(n)
		response.Set(n, v)
	}
	amount, _ := request.GetString(4)
	date, _ := request.GetString(13)
	rrn, _ := request.GetString(37)
	response.Set(5, amount)
	// Số đầu là vị trí thập phân; 0 + 0000001 biểu diễn tỷ giá 1.
	response.Set(9, "00000001")
	response.Set(15, date)
	response.Set(39, code)
	response.Set(50, "704")
	response.Set(63, "LAB0"+rrn)
	if code == "00" {
		response.Set(38, "LAB001")
		response.Set(102, "9999990000000001")
	} else {
		response.Set(102, "0")
	}
	return response, nil
}

// igo8583 bỏ bitmap phụ rỗng khi pack. Quy ước Purchase lab yêu cầu giữ bitmap này.
func packNapas(codec *packager.Codec, m *message.Message) ([]byte, error) {
	wire, err := codec.Pack(m)
	if err != nil {
		return nil, err
	}
	if strings.ContainsRune("89ABCDEFabcdef", rune(wire[8])) {
		return wire, nil
	}
	nibble, err := strconv.ParseUint(string(wire[8]), 16, 4)
	if err != nil {
		return nil, err
	}
	body := append([]byte{}, wire[4:24]...)
	body[4] = "0123456789ABCDEF"[nibble|8]
	body = append(body, []byte("0000000000000000")...)
	body = append(body, wire[24:]...)
	return append([]byte(fmt.Sprintf("%04d", len(body))), body...), nil
}
