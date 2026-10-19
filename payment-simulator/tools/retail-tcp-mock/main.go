package main

import (
	_ "embed"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"strconv"
	"time"

	"github.com/nqd2/igo8583/packager"
	"github.com/nqd2/igo8583/spec"
)

//go:embed napas_spec.json
var definition []byte

func main() {
	address := flag.String("addr", "127.0.0.1:12345", "Địa chỉ lắng nghe")
	code := flag.String("response-code", "00", "Mã phản hồi lab: 00 hoặc 05")
	delay := flag.Duration("delay", 0, "Độ trễ để thử timeout, ví dụ 5s")
	flag.Parse()
	if *code != "00" && *code != "05" {
		log.Fatal("response-code phải là 00 hoặc 05")
	}
	codec, err := spec.FromJSON(definition)
	if err != nil {
		log.Fatal(err)
	}
	listener, err := net.Listen("tcp", *address)
	if err != nil {
		log.Fatal(err)
	}
	defer listener.Close()
	log.Printf("Retail TCP LAB đang nghe tại %s; response=%s; delay=%s; chưa có PIN/MAC", *address, *code, *delay)
	for {
		conn, err := listener.Accept()
		if err != nil {
			log.Print(err)
			return
		}
		go func() {
			defer conn.Close()
			if err := serve(conn, codec, *code, *delay); err != nil {
				log.Printf("Kết nối kết thúc: %v", err)
			}
		}()
	}
}

// Dùng codec Go độc lập để kiểm tra frame Java gửi lên, không tự giả định dữ liệu luôn đúng.
func serve(conn net.Conn, codec *packager.Codec, code string, delay time.Duration) error {
	if err := conn.SetDeadline(time.Now().Add(10*time.Second + delay)); err != nil {
		return err
	}
	header := make([]byte, 4)
	if _, err := io.ReadFull(conn, header); err != nil {
		return err
	}
	for _, b := range header {
		if b < '0' || b > '9' {
			return fmt.Errorf("header không hợp lệ")
		}
	}
	length, err := strconv.Atoi(string(header))
	if err != nil || length < 20 || length > 4096 {
		return fmt.Errorf("độ dài không hợp lệ")
	}
	body := make([]byte, length)
	if _, err = io.ReadFull(conn, body); err != nil {
		return err
	}
	request, err := codec.Unpack(append(header, body...))
	if err != nil {
		return err
	}
	if request.GetMTI() != "0200" {
		return fmt.Errorf("chỉ hỗ trợ 0200 Retail lab")
	}
	for _, field := range []int{3, 4, 7, 11, 37, 49} {
		if !request.HasField(field) {
			return fmt.Errorf("thiếu DE%d", field)
		}
	}
	processing, _ := request.GetString(3)
	currency, _ := request.GetString(49)
	if processing != "000000" || currency != "704" {
		return fmt.Errorf("chỉ hỗ trợ Retail VND")
	}
	// Bài lab không chấp nhận trường ngoài tập đã công bố, đặc biệt dữ liệu thẻ.
	for field := range request.Fields() {
		switch field {
		case 0, 1, 3, 4, 7, 11, 37, 49:
		default:
			return fmt.Errorf("DE%d ngoài phạm vi lab", field)
		}
	}
	stan, _ := request.GetString(11)
	rrn, _ := request.GetString(37)
	log.Printf("RX 0200 STAN=%s RRN=%s", stan, rrn)
	response := request.Clone()
	response.SetMTI("0210")
	response.Set(39, code)
	wire, err := codec.Pack(response)
	if err != nil {
		return err
	}
	time.Sleep(delay)
	n, err := conn.Write(wire)
	if err != nil {
		return err
	}
	if n != len(wire) {
		return io.ErrShortWrite
	}
	log.Printf("TX 0210 STAN=%s RRN=%s DE39=%s", stan, rrn, code)
	return nil
}
