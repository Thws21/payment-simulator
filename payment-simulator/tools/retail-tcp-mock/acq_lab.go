package main

import (
	"fmt"
	"github.com/nqd2/igo8583/message"
	"strconv"
	"strings"
)

// Lab bốn nghiệp vụ: xác minh wire độc lập, không có PIN/MAC hoặc sổ cái ISS.
func acqLabResponse(request *message.Message, code, scenario string) (*message.Message, error) {
	get := func(n int) string { v, _ := request.GetString(n); return v }
	reversal := request.GetMTI() == "0420"
	if !reversal && request.GetMTI() != "0200" {
		return nil, fmt.Errorf("mti")
	}
	processing := get(3)
	if processing != "000000" && processing != "010000" && processing != "300000" {
		return nil, fmt.Errorf("processing")
	}
	amount, err := strconv.ParseInt(get(4), 10, 64)
	if err != nil || amount%100 != 0 || (processing == "300000" && amount != 0) || (processing != "300000" && amount <= 0) {
		return nil, fmt.Errorf("amount")
	}
	allowed := map[int]bool{0: true}
	for _, n := range []int{2, 3, 4, 7, 11, 12, 13, 14, 18, 22, 25, 32, 35, 37, 41, 42, 43, 49} {
		allowed[n] = true
		if !request.HasField(n) {
			return nil, fmt.Errorf("missing field %d", n)
		}
	}
	if reversal {
		allowed[90] = true
		allowed[15] = true
		if len(get(15)) != 4 {
			return nil, fmt.Errorf("settlement date")
		}
		data := get(90)
		if len(data) != 42 || !strings.HasPrefix(data, "0200") || !strings.HasSuffix(data, "00000000000") {
			return nil, fmt.Errorf("original data")
		}
		for _, c := range data {
			if c < '0' || c > '9' {
				return nil, fmt.Errorf("original data digits")
			}
		}
		acquirer, _ := strconv.ParseInt(get(32), 10, 64)
		if data[20:31] != fmt.Sprintf("%011d", acquirer) {
			return nil, fmt.Errorf("original acquirer")
		}
	}
	for n := range request.Fields() {
		if !allowed[n] {
			return nil, fmt.Errorf("unexpected field %d", n)
		}
	}
	if get(22) != "022" || get(25) != "00" || get(49) != "704" || !strings.HasPrefix(get(2), "999999") || !strings.HasPrefix(get(35), get(2)+"="+get(14)) {
		return nil, fmt.Errorf("branch")
	}
	if processing == "010000" && !strings.HasPrefix(get(41), "LABATM") {
		return nil, fmt.Errorf("cash terminal")
	}
	response := message.New()
	response.SetMTI("0210")
	if reversal {
		response.SetMTI("0430")
	}
	for _, n := range []int{2, 3, 4, 7, 11, 12, 13, 18, 32, 37, 41, 49} {
		response.Set(n, get(n))
	}
	response.Set(5, get(4))
	response.Set(9, "00000001")
	response.Set(15, get(13))
	if reversal {
		response.Set(15, get(15))
	}
	response.Set(39, code)
	response.Set(50, "704")
	response.Set(63, "LAB0"+get(37))
	if code == "00" {
		response.Set(38, "LAB001")
		response.Set(102, "9999990000000001")
	} else {
		response.Set(102, "0")
	}
	if (processing == "300000" || processing == "010000") && !reversal {
		balances := "0002704C0002500000000001704C000300000000"
		if code != "00" {
			balances = strings.Repeat("0", 40)
		} else if processing == "300000" {
			switch scenario {
			case "balance-zero":
				balances = "0002704C0000000000000001704C000000000000"
			case "balance-negative":
				balances = "0002704D0002500000000001704D000300000000"
			case "balance-malformed":
				balances = "INVALID"
			case "balance-overflow":
				balances = "0002704CE000000000000001704CE00000000000"
			case "balance-currency":
				balances = "0002840C0002500000000001840C000300000000"
			}
		}
		if processing == "010000" || scenario != "balance-missing" {
			response.Set(54, balances)
		}
	}
	return response, nil
}
