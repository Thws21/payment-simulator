package vn.acq.simulator.catalog;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {
    private final CatalogService catalog;
    public CatalogController(CatalogService catalog){this.catalog=catalog;}
    @GetMapping
    ResponseEntity<Map<String,Object>> get(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment){
        return ResponseEntity.ok().header("Cache-Control","no-store")
            .body(catalog.getCatalog(UUID.fromString(jwt.getSubject()),environment));
    }
}
