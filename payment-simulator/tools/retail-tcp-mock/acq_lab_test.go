package main

import (
	"bytes"
	"encoding/hex"
	"encoding/json"
	"github.com/nqd2/igo8583/message"
	"github.com/nqd2/igo8583/spec"
	"io"
	"net"
	"os"
	"strconv"
	"testing"
	"time"
)

func TestAcqLabGoldenVectors(t *testing.T) {
	data, err := os.ReadFile("../../test-vectors/acq-iso-lab-v1.json")
	if err != nil {
		t.Fatal(err)
	}
	var vectors []struct {
		Name     string
		MTI      string
		Fields   map[string]string
		Binary   []int
		FrameHex string
	}
	if err = json.Unmarshal(data, &vectors); err != nil {
		t.Fatal(err)
	}
	codec, err := spec.FromJSON(definition)
	if err != nil {
		t.Fatal(err)
	}
	for _, v := range vectors {
		t.Run(v.Name, func(t *testing.T) {
			expected, err := hex.DecodeString(v.FrameHex)
			if err != nil {
				t.Fatal(err)
			}
			decoded, err := codec.Unpack(expected)
			if err != nil {
				t.Fatalf("decode: %v", err)
			}
			if decoded.GetMTI() != v.MTI {
				t.Fatal("mti")
			}
			m := message.New()
			m.SetMTI(v.MTI)
			for k, value := range v.Fields {
				n, _ := strconv.Atoi(k)
				binary := false
				for _, b := range v.Binary {
					if b == n {
						binary = true
					}
				}
				if binary {
					raw, _ := hex.DecodeString(value)
					m.SetBytes(n, raw)
				} else {
					got, ok := decoded.GetString(n)
					if !ok || got != value {
						t.Fatalf("DE%d mismatch", n)
					}
					m.Set(n, value)
				}
			}
			wire, err := packNapas(codec, m)
			if err != nil {
				t.Fatalf("encode: %v", err)
			}
			if !bytes.Equal(wire, expected) {
				t.Fatal("golden bytes mismatch")
			}
			if v.Name == "retail-request" {
				response, err := napasResponse(decoded, "00")
				if err != nil {
					t.Fatal(err)
				}
				wire, err = codec.Pack(response)
				if err != nil {
					t.Fatal(err)
				}
				want, _ := hex.DecodeString(vectors[1].FrameHex)
				if !bytes.Equal(wire, want) {
					t.Fatal("SW/ISS response mismatch")
				}
			}
		})
	}
}

func TestAcqResponseBuildersMatchGolden(t *testing.T) {
	data, err := os.ReadFile("../../test-vectors/acq-iso-lab-v1.json")
	if err != nil {
		t.Fatal(err)
	}
	var vectors []struct {
		MTI      string
		Fields   map[string]string
		FrameHex string
	}
	if err = json.Unmarshal(data, &vectors); err != nil {
		t.Fatal(err)
	}
	codec, err := spec.FromJSON(definition)
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < len(vectors); i += 2 {
		wire, _ := hex.DecodeString(vectors[i].FrameHex)
		request, err := codec.Unpack(wire)
		if err != nil {
			t.Fatal(err)
		}
		response, err := acqLabResponse(request, "00", "normal")
		if err != nil {
			t.Fatal(err)
		}
		got, err := packNapas(codec, response)
		if err != nil {
			t.Fatal(err)
		}
		expected, _ := hex.DecodeString(vectors[i+1].FrameHex)
		if !bytes.Equal(got, expected) {
			t.Fatalf("response mismatch for vector %d", i)
		}
	}
}

func TestAcqMixedBusinessesReorderOnOneSocket(t *testing.T) {
	data, err := os.ReadFile("../../test-vectors/acq-iso-lab-v1.json")
	if err != nil {
		t.Fatal(err)
	}
	var vectors []struct{ FrameHex string }
	if err = json.Unmarshal(data, &vectors); err != nil {
		t.Fatal(err)
	}
	codec, err := spec.FromJSON(definition)
	if err != nil {
		t.Fatal(err)
	}
	client, server := net.Pipe()
	done := make(chan struct{})
	go func() {
		defer close(done)
		defer server.Close()
		servePersistentNapas(server, codec, "00", 0, "reorder", &connectionTrace{profile: "acq-iso-lab-v1"})
	}()
	defer func() { client.Close(); <-done }()
	client.SetDeadline(time.Now().Add(3 * time.Second))
	for i := 0; i < 4; i++ {
		wire, _ := hex.DecodeString(vectors[i*2].FrameHex)
		request, err := codec.Unpack(wire)
		if err != nil {
			t.Fatal(err)
		}
		request.Set(11, strconv.Itoa(100010+i))
		frame, err := packNapas(codec, request)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = client.Write(frame); err != nil {
			t.Fatal(err)
		}
	}
	seen := map[string]bool{}
	for i := 0; i < 4; i++ {
		header := make([]byte, 4)
		if _, err = io.ReadFull(client, header); err != nil {
			t.Fatal(err)
		}
		size, _ := strconv.Atoi(string(header))
		body := make([]byte, size)
		if _, err = io.ReadFull(client, body); err != nil {
			t.Fatal(err)
		}
		response, err := codec.Unpack(append(header, body...))
		if err != nil {
			t.Fatal(err)
		}
		stan, _ := response.GetString(11)
		processing, _ := response.GetString(3)
		if i == 0 && stan == "100010" {
			t.Fatal("not reordered")
		}
		seen[response.GetMTI()+"|"+processing] = true
	}
	if len(seen) != 4 {
		t.Fatal("missing business response")
	}
}
