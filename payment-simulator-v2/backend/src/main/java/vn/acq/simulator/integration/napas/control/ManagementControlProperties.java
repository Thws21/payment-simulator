package vn.acq.simulator.integration.napas.control;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("acq.management")
public record ManagementControlProperties(boolean enabled,String bindAddress,int port,String secret,boolean allowContainerBind) {
    public void validate() {
        if(port<0 || port>65535 || !("127.0.0.1".equals(bindAddress)||"::1".equals(bindAddress)||allowContainerBind && "0.0.0.0".equals(bindAddress))
            || secret==null || !secret.matches("[!-~]{32,256}")) throw new IllegalStateException("Invalid internal management configuration");
    }
    @Override public String toString() { return "ManagementControlProperties[enabled="+enabled+",secret=redacted]"; }
}
