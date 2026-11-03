package vn.acq.simulator.profile;

import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.catalog.CatalogService;

@RestController
@RequestMapping("/api/v1/master-data/profiles")
public class TestProfileController {
    private final CatalogService catalog;
    private final CurrentUserService users;
    public TestProfileController(CatalogService catalog,CurrentUserService users){this.catalog=catalog;this.users=users;}
    @GetMapping
    List<Map<String,Object>> profiles(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment){
        users.requireActive(jwt.getSubject());return catalog.profiles(environment);
    }
}
