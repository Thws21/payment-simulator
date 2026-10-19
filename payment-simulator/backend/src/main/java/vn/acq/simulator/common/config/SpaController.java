package vn.acq.simulator.common.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {
    // Refresh route trả index React; API vẫn giữ endpoint và quyền truy cập riêng.
    @GetMapping({"/pos", "/pos/{*path}", "/mobile", "/mobile/{*path}", "/admin", "/admin/{*path}"})
    public String index(){return "forward:/index.html";}
}
