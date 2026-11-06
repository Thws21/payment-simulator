package vn.acq.simulator.common.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {
    // Refresh route trả index React; API vẫn giữ endpoint và quyền truy cập riêng.
    @GetMapping({"/pos", "/pos/{*path}", "/atm", "/atm/{*path}", "/admin", "/admin/{*path}"})
    public String index(){return "forward:/index.html";}

    // Route đã bỏ trả 404 trực tiếp; tránh dispatch /error biến lỗi trang thành yêu cầu đăng nhập.
    @GetMapping({"/mobile", "/mobile/{*path}"})
    public org.springframework.http.ResponseEntity<Void> removedMobile(){
        return org.springframework.http.ResponseEntity.notFound().build();
    }
}
