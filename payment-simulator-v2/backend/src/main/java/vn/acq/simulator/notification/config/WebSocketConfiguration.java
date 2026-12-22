package vn.acq.simulator.notification.config;
import org.springframework.context.annotation.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;
import vn.acq.simulator.notification.TransactionSocketHandler;
@Configuration(proxyBeanMethods=false)
@EnableWebSocket
public class WebSocketConfiguration implements WebSocketConfigurer {
    private final TransactionSocketHandler handler;private final SessionHandshake handshake;
    public WebSocketConfiguration(TransactionSocketHandler handler,SessionHandshake handshake) {this.handler=handler;this.handshake=handshake;}
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {registry.addHandler(handler,"/ws").addInterceptors(handshake).setAllowedOrigins(handshake.allowedOrigins());}
    @Bean public ServletServerContainerFactoryBean webSocketContainer() {
        var factory=new ServletServerContainerFactoryBean();factory.setMaxTextMessageBufferSize(1024);factory.setMaxBinaryMessageBufferSize(1024);factory.setAsyncSendTimeout(5000L);return factory;
    }
}
