package main

import (
	"bytes"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"reflect"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/nqd2/igo8583/message"
	"github.com/nqd2/igo8583/packager"
	"github.com/nqd2/igo8583/spec"
)

func traceFixture(t *testing.T, index int) (*packager.Codec, []byte, *message.Message) {
	t.Helper()
	data, err := os.ReadFile("../../test-vectors/napas-v1.json")
	if err != nil {
		t.Fatal(err)
	}
	var vectors []struct{ FrameHex string }
	if err = json.Unmarshal(data, &vectors); err != nil {
		t.Fatal(err)
	}
	wire, err := hex.DecodeString(vectors[index].FrameHex)
	if err != nil {
		t.Fatal(err)
	}
	codec, err := spec.FromJSON(definition)
	if err != nil {
		t.Fatal(err)
	}
	m, err := codec.Unpack(wire)
	if err != nil {
		t.Fatal("cannot decode fixture")
	}
	return codec, wire, m
}

func testTrace(t *testing.T, output io.Writer, id uint64, profile string) *connectionTrace {
	t.Helper()
	names, err := traceFieldNames(definition)
	if err != nil {
		t.Fatal(err)
	}
	return &connectionTrace{enabled: true, id: id, profile: profile, names: names, logger: log.New(output, "", 0)}
}

func TestTraceGoldenFrames(t *testing.T) {
	for i := 0; i < 3; i++ {
		t.Run(strconv.Itoa(i), func(t *testing.T) {
			_, wire, m := traceFixture(t, i)
			var out bytes.Buffer
			trace := testTrace(t, &out, 1, "napas-retail-v1")
			trace.message("RX", wire, m)
			text := out.String()
			for _, want := range []string{"[conn=1 profile=napas-retail-v1] RX", "MTI=" + strconv.Quote(m.GetMTI()), fmt.Sprintf("Body bytes: %d", len(wire)-4), fmt.Sprintf("Frame bytes: %d", len(wire)), "Primary bitmap: " + string(wire[8:24]), "Secondary bitmap: " + string(wire[24:40])} {
				if !strings.Contains(text, want) {
					t.Fatalf("missing trace metadata: %s", want)
				}
			}
			ids := []int{}
			for _, match := range regexp.MustCompile(`(?m)^DE([0-9]{3}) `).FindAllStringSubmatch(text, -1) {
				n, _ := strconv.Atoi(match[1])
				ids = append(ids, n)
			}
			if !sort.IntsAreSorted(ids) || len(ids) != len(m.Fields())-1 {
				t.Fatal("DE order or count mismatch")
			}
			if strings.Contains(text, hex.EncodeToString(wire)) || strings.Contains(text, "9999990000000014") || strings.Contains(text, "9999990000000001") {
				t.Fatal("raw frame or PAN leaked")
			}
			if i == 0 && !strings.Contains(text, "Secondary bitmap: 0000000000000000") {
				t.Fatal("empty secondary bitmap lost")
			}
		})
	}
}

func TestTraceRedactsSensitiveAndUnknownFieldsAndEscapesControls(t *testing.T) {
	_, wire, original := traceFixture(t, 0)
	m := original.Clone()
	for _, n := range []int{2, 14, 35, 36, 45, 48, 52, 53, 54, 55, 56, 60, 102, 103, 104, 105, 120, 128} {
		m.Set(n, fmt.Sprintf("SECRET-%d", n))
	}
	m.SetBytes(55, []byte("SECRET-BINARY"))
	m.Set(43, "SHOP\r\nFORGED\tLINE")
	m.Set(11, "\nFORGED-STAN")
	var out bytes.Buffer
	trace := testTrace(t, &out, 9, "napas-retail-v1")
	trace.message("RX", wire, m)
	trace.failure("VALIDATE_REQUEST", fmt.Errorf("SECRET-ERROR"))
	text := out.String()
	if strings.Contains(text, "SECRET") || strings.Contains(text, "\nFORGED") {
		t.Fatal("sensitive value or injected line leaked")
	}
	if !strings.Contains(text, `"SHOP\r\nFORGED\tLINE"`) || !strings.Contains(text, "DE056 Unknown field") || strings.Count(text, "[REDACTED]") != 18 {
		t.Fatal("redaction or escaping missing")
	}
}

func TestTraceAllowlistMatchesBackendCatalog(t *testing.T) {
	data, err := os.ReadFile("../../docs/napas-field-catalog.md")
	if err != nil {
		t.Fatal(err)
	}
	expected := map[int]bool{}
	for _, line := range strings.Split(string(data), "\n") {
		columns := strings.Split(line, "|")
		if len(columns) < 9 || strings.TrimSpace(columns[7]) != "plain" {
			continue
		}
		n, err := strconv.Atoi(strings.TrimSpace(columns[1]))
		if err == nil {
			expected[n] = true
		}
	}
	if len(expected) == 0 || !reflect.DeepEqual(expected, visibleTraceFields) {
		t.Fatal("trace allowlist differs from reviewed backend field catalog")
	}
}

func TestTraceDisabledAndMalformedFrame(t *testing.T) {
	_, wire, m := traceFixture(t, 0)
	var out bytes.Buffer
	trace := testTrace(t, &out, 1, "napas-retail-v1")
	trace.enabled = false
	trace.message("RX", wire, m)
	trace.failure("DECODE", fmt.Errorf("secret"))
	if out.Len() != 0 {
		t.Fatal("trace should default to silent when disabled")
	}
	trace.enabled = true
	for _, bad := range [][]byte{nil, []byte("SECRET"), []byte("00200200ZZZZZZZZZZZZZZZZ")} {
		trace.message("RX", bad, m)
	}
	if strings.Contains(out.String(), "SECRET") || strings.Contains(out.String(), " RX ") || strings.Count(out.String(), "ERROR stage=TRACE_FRAME") != 3 {
		t.Fatal("malformed trace exposed a frame")
	}
}

func TestTraceConcurrentBlocksStayTogether(t *testing.T) {
	_, wire, m := traceFixture(t, 0)
	var out bytes.Buffer
	logger := log.New(&out, "", 0)
	var wg sync.WaitGroup
	for i := 1; i <= 24; i++ {
		trace := testTrace(t, io.Discard, uint64(i), "napas-retail-v1")
		trace.logger = logger
		wg.Add(1)
		go func() { defer wg.Done(); trace.message("RX", wire, m) }()
	}
	wg.Wait()
	blocks := regexp.MustCompile(`(?ms)^\[conn=([0-9]+) profile=[^\n]+\] RX.*?^\[conn=([0-9]+)\] END RX\n`).FindAllStringSubmatch(out.String(), -1)
	if len(blocks) != 24 {
		t.Fatal("missing or interleaved blocks")
	}
	for _, block := range blocks {
		if block[1] != block[2] || strings.Count(block[0], "[conn=") != 2 {
			t.Fatal("interleaved connection trace")
		}
	}
}

// Socket giả kiểm tra thứ tự ghi/log và các nhánh lỗi mà không phụ thuộc timing TCP của hệ điều hành.
type traceMemoryConn struct {
	*bytes.Reader
	written    bytes.Buffer
	mode       string
	writeCalls int
}

func (c *traceMemoryConn) Write(p []byte) (int, error) {
	c.writeCalls++
	if c.mode == "fail" {
		return 0, io.ErrClosedPipe
	}
	if c.mode == "zero" {
		return 0, nil
	}
	if c.mode == "partial" && len(p) > 1 {
		return c.written.Write(p[:len(p)/2])
	}
	return c.written.Write(p)
}
func (c *traceMemoryConn) Close() error                     { return nil }
func (c *traceMemoryConn) LocalAddr() net.Addr              { return &net.TCPAddr{} }
func (c *traceMemoryConn) RemoteAddr() net.Addr             { return &net.TCPAddr{} }
func (c *traceMemoryConn) SetDeadline(time.Time) error      { return nil }
func (c *traceMemoryConn) SetReadDeadline(time.Time) error  { return nil }
func (c *traceMemoryConn) SetWriteDeadline(time.Time) error { return nil }

func TestTraceReadDecodeAndValidationErrors(t *testing.T) {
	codec, wire, m := traceFixture(t, 0)
	badRequest := m.Clone()
	badRequest.Set(3, "111111")
	badWire, err := packNapas(codec, badRequest)
	if err != nil {
		t.Fatal(err)
	}
	cases := []struct {
		data  []byte
		stage string
		rx    bool
	}{
		{[]byte("SECRET"), "FRAME_HEADER", false},
		{wire[:len(wire)-1], "READ_BODY", false},
		{append([]byte("0036"), []byte("0200ZZZZZZZZZZZZZZZZ0000000000000000")...), "DECODE", false},
		{badWire, "VALIDATE_REQUEST", true},
	}
	for _, tc := range cases {
		var out bytes.Buffer
		conn := &traceMemoryConn{Reader: bytes.NewReader(tc.data)}
		if err := serveNapas(conn, codec, "00", 0, testTrace(t, &out, 1, "napas-retail-v1")); err == nil {
			t.Fatal("invalid input accepted")
		}
		text := out.String()
		if !strings.Contains(text, "ERROR stage="+tc.stage) || strings.Contains(text, "SECRET") || strings.Contains(text, " TX ") || strings.Contains(text, " RX ") != tc.rx {
			t.Fatalf("wrong trace stage: %s", tc.stage)
		}
	}
}

func TestTraceWriteFailuresNeverLogTx(t *testing.T) {
	codec, wire, m := traceFixture(t, 0)
	for _, profile := range []string{"lab", "napas-retail-v1"} {
		request := wire
		if profile == "lab" {
			small := message.New()
			small.SetMTI("0200")
			for _, n := range []int{3, 4, 7, 11, 37, 49} {
				v, _ := m.GetString(n)
				small.Set(n, v)
			}
			var err error
			request, err = codec.Pack(small)
			if err != nil {
				t.Fatal(err)
			}
		}
		for _, mode := range []string{"fail", "zero", "partial"} {
			var out bytes.Buffer
			conn := &traceMemoryConn{Reader: bytes.NewReader(request), mode: mode}
			trace := testTrace(t, &out, 1, profile)
			var err error
			if profile == "lab" {
				err = serve(conn, codec, "00", 0, trace)
			} else {
				err = serveNapas(conn, codec, "00", 0, trace)
			}
			success := profile == "napas-retail-v1" && mode == "partial"
			if success {
				if err != nil || !strings.Contains(out.String(), " TX ") || conn.writeCalls < 2 {
					t.Fatal("partial writes did not complete before TX")
				}
				if _, err := codec.Unpack(conn.written.Bytes()); err != nil {
					t.Fatal("partial write frame invalid")
				}
			} else if err == nil || strings.Contains(out.String(), " TX ") || !strings.Contains(out.String(), "ERROR stage=WRITE_RESPONSE") {
				t.Fatal("failed write logged as TX")
			}
		}
	}
}

func TestLabTraceAndDefaultCompactLog(t *testing.T) {
	codec, _, source := traceFixture(t, 0)
	request := message.New()
	request.SetMTI("0200")
	for _, n := range []int{3, 4, 7, 11, 37, 49} {
		value, _ := source.GetString(n)
		request.Set(n, value)
	}
	wire, err := codec.Pack(request)
	if err != nil {
		t.Fatal(err)
	}
	var compact bytes.Buffer
	original := log.Writer()
	log.SetOutput(&compact)
	defer log.SetOutput(original)
	for _, enabled := range []bool{false, true} {
		var out bytes.Buffer
		trace := testTrace(t, &out, 1, "lab")
		trace.enabled = enabled
		conn := &traceMemoryConn{Reader: bytes.NewReader(wire)}
		if err := serve(conn, codec, "00", 0, trace); err != nil {
			t.Fatal(err)
		}
		if enabled {
			if strings.Count(out.String(), "Secondary bitmap: (absent)") != 2 ||
				!strings.Contains(out.String(), "DE039") || !strings.Contains(out.String(), "END TX") {
				t.Fatal("lab trace missing request/response or absent bitmap")
			}
		} else if out.Len() != 0 || !strings.Contains(compact.String(), "RX 0200 STAN=000006") ||
			!strings.Contains(compact.String(), "TX 0210 STAN=000006") || !strings.Contains(compact.String(), "DE39=00") {
			t.Fatal("default compact logging changed")
		}
	}
}

func TestNapasRequiresSecondaryEvenWhenTraceDisabled(t *testing.T) {
	codec, _, request := traceFixture(t, 0)
	// Packager tự bỏ bitmap phụ rỗng; nhánh NAPAS vẫn phải từ chối dù trace tắt.
	wire, err := codec.Pack(request)
	if err != nil {
		t.Fatal(err)
	}
	conn := &traceMemoryConn{Reader: bytes.NewReader(wire)}
	if err := serveNapas(conn, codec, "00", 0, nil); err == nil || conn.written.Len() != 0 {
		t.Fatal("secondary bitmap policy changed when trace is disabled")
	}
}

func TestTraceTwoRetailRequestsOverTcp(t *testing.T) {
	codec, firstWire, firstRequest := traceFixture(t, 0)
	_, firstResponse, _ := traceFixture(t, 1)
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	var out bytes.Buffer
	logger := log.New(&out, "", log.LstdFlags)
	peerDone := make(chan error, 1)
	go func() {
		for i := 1; i <= 2; i++ {
			conn, err := listener.Accept()
			if err != nil {
				peerDone <- err
				return
			}
			names, _ := traceFieldNames(definition)
			trace := &connectionTrace{enabled: true, id: uint64(i), profile: "napas-retail-v1", names: names, logger: logger}
			err = serveNapas(conn, codec, "00", 0, trace)
			conn.Close()
			if err != nil {
				peerDone <- err
				return
			}
		}
		peerDone <- nil
	}()
	second := firstRequest.Clone()
	second.Set(11, "000007")
	second.Set(37, "629203000007")
	secondWire, err := packNapas(codec, second)
	if err != nil {
		t.Fatal(err)
	}
	for i, wire := range [][]byte{firstWire, secondWire} {
		conn, err := net.DialTimeout("tcp", listener.Addr().String(), time.Second)
		if err != nil {
			t.Fatal(err)
		}
		conn.SetDeadline(time.Now().Add(3 * time.Second))
		if _, err = conn.Write(wire); err != nil {
			t.Fatal(err)
		}
		response, err := io.ReadAll(conn)
		conn.Close()
		if err != nil {
			t.Fatal(err)
		}
		if i == 0 && !bytes.Equal(response, firstResponse) {
			t.Fatal("trace changed golden response bytes")
		}
		parsed, err := codec.Unpack(response)
		if err != nil {
			t.Fatal(err)
		}
		want := fmt.Sprintf("%06d", 6+i)
		got, _ := parsed.GetString(11)
		if got != want {
			t.Fatal("STAN mismatch")
		}
	}
	if err := <-peerDone; err != nil {
		t.Fatal(err)
	}
	text := out.String()
	if strings.Count(text, ` RX MTI="0200"`) != 2 || strings.Count(text, ` TX MTI="0210"`) != 2 {
		t.Fatal("missing RX/TX pair")
	}
	for _, stan := range []string{"000006", "000007"} {
		if strings.Count(text, "STAN="+strconv.Quote(stan)) != 2 {
			t.Fatal("correlation missing in trace")
		}
	}
	if strings.Contains(text, "9999990000000014") {
		t.Fatal("PAN leaked over TCP trace")
	}
	t.Log("Two TCP request/response pairs verified; golden bytes unchanged; sensitive fields redacted.")
}
