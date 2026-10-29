package main

import (
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"sort"
	"strconv"
	"strings"

	"github.com/nqd2/igo8583/message"
	"github.com/nqd2/igo8583/packager"
)

type connectionTrace struct {
	enabled bool
	id      uint64
	profile string
	names   map[int]string
	logger  *log.Logger
}

// Chỉ cho phép các trường công khai giống FieldDefinitions phía Java; trường mới mặc định bị che.
var visibleTraceFields = map[int]bool{
	3: true, 4: true, 5: true, 6: true, 7: true, 9: true, 10: true,
	11: true, 12: true, 13: true, 15: true, 18: true, 19: true,
	22: true, 23: true, 25: true, 26: true, 32: true, 37: true,
	38: true, 39: true, 41: true, 42: true, 43: true,
	49: true, 50: true, 51: true, 62: true, 63: true, 70: true, 90: true, 100: true,
}

func traceFieldNames(data []byte) (map[int]string, error) {
	var schema struct {
		Fields map[string]struct {
			Name string `json:"name"`
		} `json:"fields"`
	}
	if err := json.Unmarshal(data, &schema); err != nil {
		return nil, err
	}
	names := make(map[int]string, len(schema.Fields))
	for key, field := range schema.Fields {
		n, err := strconv.Atoi(key)
		if err != nil {
			return nil, fmt.Errorf("invalid trace field number")
		}
		names[n] = field.Name
	}
	return names, nil
}

func (t *connectionTrace) active() bool { return t != nil && t.enabled }

func (t *connectionTrace) failure(stage string, err error) error {
	if t.active() {
		// Không in err: thư viện bên ngoài có thể gắn dữ liệu đầu vào vào thông báo lỗi.
		t.logger.Printf("[conn=%d profile=%s] ERROR stage=%s", t.id, t.profile, stage)
	}
	return err
}

func (t *connectionTrace) message(direction string, frame []byte, m *message.Message) {
	if !t.active() {
		return
	}
	primary, secondary, ok := traceBitmaps(frame)
	if !ok {
		t.failure("TRACE_FRAME", fmt.Errorf("invalid trace frame"))
		return
	}
	var out strings.Builder
	stan, _ := m.GetString(11)
	rrn, _ := m.GetString(37)
	fmt.Fprintf(&out, "[conn=%d profile=%s] %s MTI=%s STAN=%s RRN=%s\n",
		t.id, t.profile, direction, strconv.Quote(m.GetMTI()), strconv.Quote(stan), strconv.Quote(rrn))
	fmt.Fprintf(&out, "Body bytes: %d\nFrame bytes: %d\nPrimary bitmap: %s\nSecondary bitmap: %s\n",
		len(frame)-4, len(frame), primary, secondary)
	ids := make([]int, 0, len(m.Fields()))
	for id := range m.Fields() {
		if id != 0 && id != 1 && id != 65 {
			ids = append(ids, id)
		}
	}
	sort.Ints(ids)
	for _, id := range ids {
		name, known := t.names[id]
		if !known {
			name = "Unknown field"
		}
		value := "[REDACTED]"
		if known && visibleTraceFields[id] {
			if text, ok := m.GetString(id); ok {
				// Quote giữ nguyên số 0 đầu và escape CR/LF, tab, ký tự điều khiển.
				value = strconv.Quote(text)
			}
		}
		fmt.Fprintf(&out, "DE%03d %-48s = %s\n", id, name, value)
	}
	fmt.Fprintf(&out, "[conn=%d] END %s", t.id, direction)
	// Logger khóa cả khối; nhiều goroutine không thể xen các dòng DE vào nhau.
	t.logger.Print(out.String())
}

// Bitmap được lấy từ frame thật, kể cả bitmap phụ rỗng mà packager có thể bỏ khi pack lại.
func traceBitmaps(frame []byte) (string, string, bool) {
	if len(frame) < 24 {
		return "", "", false
	}
	for _, b := range frame[:4] {
		if b < '0' || b > '9' {
			return "", "", false
		}
	}
	n, _ := strconv.Atoi(string(frame[:4]))
	if n != len(frame)-4 {
		return "", "", false
	}
	primary := string(frame[8:24])
	bits, err := hex.DecodeString(primary)
	if err != nil {
		return "", "", false
	}
	secondary := "(absent)"
	if bits[0]&128 != 0 {
		if len(frame) < 40 {
			return "", "", false
		}
		secondary = string(frame[24:40])
		if _, err := hex.DecodeString(secondary); err != nil {
			return "", "", false
		}
	}
	return primary, secondary, true
}

// Chỉ đọc một frame trên mỗi kết nối như trước; không thay policy của hai profile.
func readMockRequest(conn net.Conn, codec *packager.Codec, minLength, maxLength int, requireSecondary bool, trace *connectionTrace) (*message.Message, error) {
	header := make([]byte, 4)
	if _, err := io.ReadFull(conn, header); err != nil {
		return nil, trace.failure("READ_HEADER", err)
	}
	for _, b := range header {
		if b < '0' || b > '9' {
			return nil, trace.failure("FRAME_HEADER", fmt.Errorf("invalid header"))
		}
	}
	length, _ := strconv.Atoi(string(header))
	if length < minLength || length > maxLength {
		return nil, trace.failure("FRAME_LENGTH", fmt.Errorf("invalid length"))
	}
	body := make([]byte, length)
	if _, err := io.ReadFull(conn, body); err != nil {
		return nil, trace.failure("READ_BODY", err)
	}
	frame := append(header, body...)
	request, err := codec.Unpack(frame)
	if err != nil {
		return nil, trace.failure("DECODE", fmt.Errorf("decode failed"))
	}
	trace.message("RX", frame, request)
	if requireSecondary {
		_, secondary, ok := traceBitmaps(frame)
		if !ok || secondary == "(absent)" {
			return nil, trace.failure("VALIDATE_REQUEST", fmt.Errorf("secondary bitmap required"))
		}
	}
	return request, nil
}
