package vn.acq.simulator.common.security;

import java.util.UUID;

public record Actor(UUID id,String role) {
    public Actor {
        if(id==null || !("ADMIN".equals(role)||"TESTER".equals(role))) throw new IllegalArgumentException("Invalid actor");
    }
    public boolean isAdmin() { return "ADMIN".equals(role); }
}
