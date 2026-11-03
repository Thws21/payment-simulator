package vn.acq.simulator.terminal;

import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.catalog.CatalogService;

@RestController
@RequestMapping("/api/v1/master-data/terminals")
public class TerminalController {
    private final CatalogService catalog;
    private final CurrentUserService users;
    public TerminalController(CatalogService catalog,CurrentUserService users){this.catalog=catalog;this.users=users;}
    @GetMapping
    List<Map<String,Object>> terminals(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment,
                                      @RequestParam(required=false) String transactionType){
        users.requireActive(jwt.getSubject());return catalog.terminals(environment,transactionType);
    }
}
