package main

import (
	_ "embed"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"sync/atomic"
	"time"

	"github.com/nqd2/igo8583/packager"
	"github.com/nqd2/igo8583/spec"
)

//go:embed napas_spec.json
var definition []byte

func main() {
	address := flag.String("addr", "127.0.0.1:12345", "Địa chỉ lắng nghe")
	code := flag.String("response-code", "00", "Mã phản hồi lab: 00, 05 hoặc 91")
	delay := flag.Duration("delay", 0, "Độ trễ để thử timeout, ví dụ 5s")
	profile := flag.String("profile", "lab", "lab hoặc napas-retail-v1 (cổng đề xuất 12346)")
	traceEnabled := flag.Bool("trace", false, "In RX/TX, bitmap và từng DE đã lọc dữ liệu")
	persistent := flag.Bool("persistent", false, "Đọc nhiều request trên cùng socket (NAPAS Retail)")
	scenario := flag.String("scenario", "normal", "normal, silent, late, wrong-correlation, duplicate, conflict, malformed, disconnect, reorder")
	flag.Parse()
	if !validScenario(*scenario) || (*persistent && *profile != "napas-retail-v1" && *profile != "acq-iso-lab-v1") {
		log.Fatal("scenario hoặc profile persistent không hợp lệ")
	}
	if *code != "00" && *code != "05" && *code != "91" && *code != "68" {
		log.Fatal("response-code phải là 00, 05 hoặc 91")
	}
	if *profile != "lab" && *profile != "napas-retail-v1" && *profile != "acq-iso-lab-v1" {
		log.Fatal("profile không hợp lệ")
	}
	codec, err := spec.FromJSON(definition)
	if err != nil {
		log.Fatal(err)
	}
	names, err := traceFieldNames(definition)
	if err != nil {
		log.Fatal("Không đọc được tên trường cho trace")
	}
	listener, err := net.Listen("tcp", *address)
	if err != nil {
		log.Fatal(err)
	}
	defer listener.Close()
	log.Printf("Retail TCP LAB đang nghe tại %s; profile=%s; response=%s; delay=%s; trace=%t; chưa có PIN/MAC", *address, *profile, *code, *delay, *traceEnabled)
	var connections atomic.Uint64
	for {
		conn, err := listener.Accept()
		if err != nil {
			log.Print(err)
			return
		}
		trace := &connectionTrace{enabled: *traceEnabled, id: connections.Add(1), profile: *profile, names: names, logger: log.Default()}
		if *persistent {
			log.Printf("Persistent connection accepted id=%d", trace.id)
		}
		go func(conn net.Conn, trace *connectionTrace) {
			defer conn.Close()
			var err error
			if *profile == "napas-retail-v1" || *profile == "acq-iso-lab-v1" {
				if *profile == "acq-iso-lab-v1" && !*persistent {
					log.Print("Profile ACQ lab yêu cầu persistent")
					return
				}
				if *persistent {
					err = servePersistentNapas(conn, codec, *code, *delay, *scenario, trace)
				} else {
					err = serveNapas(conn, codec, *code, *delay, trace)
				}
			} else {
				err = serve(conn, codec, *code, *delay, trace)
			}
			if err != nil && !trace.active() {
				// Không log lỗi thư viện có thể kèm dữ liệu thẻ trong frame.
				log.Print("Kết nối kết thúc: frame hoặc I/O không hợp lệ")
			}
		}(conn, trace)
	}
}

// Dùng codec Go độc lập để kiểm tra frame Java gửi lên, không tự giả định dữ liệu luôn đúng.
func serve(conn net.Conn, codec *packager.Codec, code string, delay time.Duration, trace *connectionTrace) error {
	if err := conn.SetDeadline(time.Now().Add(10*time.Second + delay)); err != nil {
		return trace.failure("SET_DEADLINE", err)
	}
	request, err := readMockRequest(conn, codec, 20, 4096, false, trace)
	if err != nil {
		return err
	}
	if request.GetMTI() != "0200" {
		return trace.failure("VALIDATE_REQUEST", fmt.Errorf("chỉ hỗ trợ 0200 Retail lab"))
	}
	for _, field := range []int{3, 4, 7, 11, 37, 49} {
		if !request.HasField(field) {
			return trace.failure("VALIDATE_REQUEST", fmt.Errorf("thiếu DE%d", field))
		}
	}
	processing, _ := request.GetString(3)
	currency, _ := request.GetString(49)
	if processing != "000000" || currency != "704" {
		return trace.failure("VALIDATE_REQUEST", fmt.Errorf("chỉ hỗ trợ Retail VND"))
	}
	// Bài lab không chấp nhận trường ngoài tập đã công bố, đặc biệt dữ liệu thẻ.
	for field := range request.Fields() {
		switch field {
		case 0, 1, 3, 4, 7, 11, 37, 49:
		default:
			return trace.failure("VALIDATE_REQUEST", fmt.Errorf("DE%d ngoài phạm vi lab", field))
		}
	}
	stan, _ := request.GetString(11)
	rrn, _ := request.GetString(37)
	if !trace.active() {
		log.Printf("RX 0200 STAN=%s RRN=%s", stan, rrn)
	}
	response := request.Clone()
	response.SetMTI("0210")
	response.Set(39, code)
	wire, err := codec.Pack(response)
	if err != nil {
		return trace.failure("ENCODE", fmt.Errorf("encode failed"))
	}
	time.Sleep(delay)
	n, err := conn.Write(wire)
	if err != nil {
		return trace.failure("WRITE_RESPONSE", err)
	}
	if n != len(wire) {
		return trace.failure("WRITE_RESPONSE", io.ErrShortWrite)
	}
	trace.message("TX", wire, response)
	if !trace.active() {
		log.Printf("TX 0210 STAN=%s RRN=%s DE39=%s", stan, rrn, code)
	}
	return nil
}
