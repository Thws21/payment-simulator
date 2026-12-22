package vn.acq.simulator.integration.napas.control;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.integration.napas.NapasConnectionManager;
import vn.acq.simulator.integration.napas.dto.ControlActor;

/** Listener độc lập với servlet/session Web; không proxy cổng này ra frontend. */
@Component
public class ManagementControlServer implements AutoCloseable {
    private static final String ROOT="/internal/v1/napas-connection";
    private final ManagementControlProperties properties;
    private final NapasConnectionManager manager;
    private final ApiResponseFactory responses;
    private final ObjectMapper json;
    private final vn.acq.simulator.auth.service.AdminPasswordService passwords;
    private HttpServer server;
    private ExecutorService executor;
    public ManagementControlServer(ManagementControlProperties properties,NapasConnectionManager manager,ApiResponseFactory responses,ObjectMapper json,
            vn.acq.simulator.auth.service.AdminPasswordService passwords) {
        this.properties=properties;this.manager=manager;this.responses=responses;this.json=json;this.passwords=passwords;
    }
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() throws IOException {
        if(!properties.enabled() || server!=null) return;properties.validate();
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName(properties.bindAddress()),properties.port()),16);
        executor=Executors.newFixedThreadPool(2,Thread.ofPlatform().daemon().name("acq-v2-management-",0).factory());
        server.setExecutor(executor);server.createContext(ROOT,this::handle);
        server.createContext("/internal/v1/admin-password/recover",this::handle);server.start();
    }
    public synchronized int port() { return server==null?0:server.getAddress().getPort(); }
    private boolean authorized(String key) {
        if(key==null || key.length()>256) return false;
        try { var sha=MessageDigest.getInstance("SHA-256");return MessageDigest.isEqual(sha.digest(properties.secret().getBytes(StandardCharsets.UTF_8)),sha.digest(key.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException error) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    private void handle(HttpExchange exchange) throws IOException {
        String id=UUID.randomUUID().toString();Locale locale="en".equals(exchange.getRequestHeaders().getFirst("Accept-Language"))?Locale.ENGLISH:Locale.forLanguageTag("vi");
        ResponseEntity<?> response;
        try { response=dispatch(exchange,locale,id); }
        catch(ApiException error) { response=responses.error(error.code(),error.reasonCode(),locale,id,null,null); }
        catch(RuntimeException error) { response=responses.error("INTERNAL_ERROR",null,locale,id,null,null); }
        byte[] body=json.writeValueAsBytes(response.getBody());exchange.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        exchange.getResponseHeaders().set("X-Request-ID",id);exchange.getResponseHeaders().set("Cache-Control","no-store");exchange.getResponseHeaders().set("Vary","Accept-Language");
        try(exchange) { exchange.sendResponseHeaders(response.getStatusCode().value(),body.length);exchange.getResponseBody().write(body); }
    }
    private ResponseEntity<?> dispatch(HttpExchange exchange,Locale locale,String id) {
        var headers=exchange.getRequestHeaders();
        if(!authorized(headers.getFirst("X-ACQ-Management-Key"))) throw new ApiException("AUTHENTICATION_REQUIRED");
        if(headers.containsKey("Origin") || headers.containsKey("Cookie") || !properties.allowContainerBind() && !exchange.getRemoteAddress().getAddress().isLoopbackAddress()) throw new ApiException("ACCESS_DENIED");
        if("/internal/v1/admin-password/recover".equals(exchange.getRequestURI().getRawPath())) return recover(exchange,locale,id);
        if(exchange.getRequestURI().getRawQuery()!=null || headers.containsKey("Transfer-Encoding") || !"0".equals(headers.getFirst("Content-Length")) && headers.containsKey("Content-Length")) throw new ApiException("INVALID_REQUEST");
        String path=exchange.getRequestURI().getRawPath(),method=exchange.getRequestMethod();
        if(ROOT.equals(path)) {
            if(!"GET".equals(method)) throw new ApiException("METHOD_NOT_ALLOWED");return responses.success("NAPAS_CONNECTION_STATUS_FETCHED",manager.snapshot(),locale,id);
        }
        if(!Set.of(ROOT+"/connect",ROOT+"/disconnect").contains(path)) throw new ApiException("RESOURCE_NOT_FOUND");
        if(!"POST".equals(method)) throw new ApiException("METHOD_NOT_ALLOWED");
        var receipt=path.endsWith("/connect")?manager.connect(ControlActor.serverScript()):manager.disconnect(ControlActor.serverScript());
        return responses.success(receipt.code(),receipt.state(),locale,id);
    }
    private ResponseEntity<?> recover(HttpExchange exchange,Locale locale,String id) {
        var headers=exchange.getRequestHeaders();
        if(!"POST".equals(exchange.getRequestMethod())) throw new ApiException("METHOD_NOT_ALLOWED");
        if(exchange.getRequestURI().getRawQuery()!=null || headers.containsKey("Transfer-Encoding") ||
            !"application/json".equalsIgnoreCase(headers.getFirst("Content-Type"))) throw new ApiException("INVALID_REQUEST");
        try {
            byte[] body=exchange.getRequestBody().readNBytes(4097);
            if(body.length>4096) throw new ApiException("INVALID_REQUEST");
            var input=json.readTree(body);
            if(input==null || !input.isObject() || input.size()!=1 || !input.has("password") || !input.get("password").isTextual()) throw new ApiException("INVALID_REQUEST");
            passwords.recover(input.get("password").asText());
            return responses.success("ADMIN_PASSWORD_RECOVERED",null,locale,id);
        } catch(IOException invalid) { throw new ApiException("INVALID_REQUEST"); }
    }
    @PreDestroy @Override public synchronized void close() { if(server!=null) { server.stop(0);server=null; }if(executor!=null) executor.shutdownNow(); }
}
