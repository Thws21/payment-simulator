package main

import (
	"bytes"
	"encoding/hex"
	"encoding/json"
	"github.com/nqd2/igo8583/message"
	"github.com/nqd2/igo8583/spec"
	"os"
	"strconv"
	"testing"
)

// Expected bytes được lưu cố định, dùng chung với Java; không sinh từ codec lúc chạy test.
func TestGoldenVectors(t *testing.T) {
	data, err := os.ReadFile("../../test-vectors/napas-v1.json")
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
