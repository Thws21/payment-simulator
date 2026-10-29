package main

import (
	"io"
	"net"
	"strconv"
	"testing"
	"time"
)

func TestPersistentScenarios(t *testing.T) {
	for _, scenario := range []string{"normal", "duplicate", "conflict", "wrong-correlation", "late", "silent", "malformed", "disconnect", "reorder"} {
		t.Run(scenario, func(t *testing.T) {
			codec, wire, request := traceFixture(t, 0)
			client, server := net.Pipe()
			done := make(chan struct{})
			go func() {
				defer close(done)
				defer server.Close()
				servePersistentNapas(server, codec, "00", 20*time.Millisecond, scenario, nil)
			}()
			defer func() { client.Close(); <-done }()
			client.SetDeadline(time.Now().Add(2 * time.Second))
			if _, err := client.Write(wire); err != nil {
				t.Fatal(err)
			}
			if scenario == "reorder" {
				request.Set(11, "000002")
				second, _ := packNapas(codec, request)
				if _, err := client.Write(second); err != nil {
					t.Fatal(err)
				}
			}
			if scenario == "silent" {
				client.SetReadDeadline(time.Now().Add(80 * time.Millisecond))
			}
			header := make([]byte, 4)
			_, err := io.ReadFull(client, header)
			if scenario == "silent" || scenario == "disconnect" {
				if err == nil {
					t.Fatal("unexpected response")
				}
				return
			}
			if err != nil {
				t.Fatal(err)
			}
			if scenario == "malformed" {
				if string(header) != "0000" {
					t.Fatal("header")
				}
				return
			}
			read := func(header []byte) string {
				size, _ := strconv.Atoi(string(header))
				body := make([]byte, size)
				if _, err := io.ReadFull(client, body); err != nil {
					t.Fatal(err)
				}
				response, err := codec.Unpack(append(header, body...))
				if err != nil {
					t.Fatal(err)
				}
				if scenario == "wrong-correlation" {
					rrn, _ := response.GetString(37)
					if rrn != "999999999999" {
						t.Fatal("correlation")
					}
				}
				if scenario == "reorder" {
					stan, _ := response.GetString(11)
					if stan != "000002" {
						t.Fatal("response not reordered")
					}
				}
				code, _ := response.GetString(39)
				return code
			}
			if read(header) != "00" {
				t.Fatal("approved")
			}
			if scenario == "duplicate" || scenario == "conflict" {
				if _, err := io.ReadFull(client, header); err != nil {
					t.Fatal(err)
				}
				code := read(header)
				want := "00"
				if scenario == "conflict" {
					want = "05"
				}
				if code != want {
					t.Fatal("second response")
				}
			}
			if scenario == "normal" {
				if _, err := client.Write(wire); err != nil {
					t.Fatal(err)
				}
				if _, err := io.ReadFull(client, header); err != nil {
					t.Fatal(err)
				}
				if read(header) != "00" {
					t.Fatal("socket reuse")
				}
			}
		})
	}
}
