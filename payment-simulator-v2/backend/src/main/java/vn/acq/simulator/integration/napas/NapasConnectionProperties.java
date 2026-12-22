package vn.acq.simulator.integration.napas;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("acq.napas")
public record NapasConnectionProperties(String host,int port,boolean autoConnectOnStartup,int connectTimeoutMs,int writeTimeoutMs,
    int readTimeoutMs,int responseTimeoutMs,int echoIntervalMs,int idleReadTimeoutMs,int maxFrameBytes) {
    public boolean valid() {
        return host!=null && host.matches("[A-Za-z0-9._:-]+") && port>0 && port<=65535 && connectTimeoutMs>0 && writeTimeoutMs>0
            && readTimeoutMs>0 && responseTimeoutMs>0 && echoIntervalMs>0 && idleReadTimeoutMs>0 && maxFrameBytes>=20 && maxFrameBytes<=9995;
    }
}
