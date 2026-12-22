package vn.acq.simulator.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import vn.acq.simulator.integration.napas.NapasConnectionProperties;
import vn.acq.simulator.integration.napas.control.ManagementControlProperties;

@Configuration(proxyBeanMethods=false)
@EnableConfigurationProperties({NapasConnectionProperties.class,ManagementControlProperties.class})
public class NapasConfiguration {}
