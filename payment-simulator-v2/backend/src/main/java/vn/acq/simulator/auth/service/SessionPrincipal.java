package vn.acq.simulator.auth.service;

import java.util.UUID;

/** Chỉ ở bộ nhớ server, không serialize ra HTTP/WS. */
public record SessionPrincipal(UUID userId,String role,long authVersion) {}
