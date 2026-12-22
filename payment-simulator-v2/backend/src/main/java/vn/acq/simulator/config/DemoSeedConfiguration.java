package vn.acq.simulator.config;

import java.nio.file.Files;
import java.nio.file.Path;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.acq.simulator.user.service.DemoBootstrapService;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="acq.demo.enabled",havingValue="true")
public class DemoSeedConfiguration {
 @Bean ApplicationRunner initializeDemo(DemoBootstrapService service,ObjectMapper json,
   @Value("${acq.demo.admin-username:Admin}")String admin,@Value("${acq.demo.admin-password:}")String adminPassword,
   @Value("${acq.demo.tester-username:Tester}")String tester,@Value("${acq.demo.tester-password:}")String testerPassword,
   @Value("${acq.demo.catalog-file:}")String file){
   return args->{
     try {
       DemoBootstrapService.Catalog catalog=null;
       if(!file.isBlank()){
         Path path=Path.of(file);if(!Files.isRegularFile(path)||Files.size(path)>1_048_576)throw new IllegalStateException();
         catalog=json.readValue(Files.readAllBytes(path),DemoBootstrapService.Catalog.class);
       }
       service.initialize(new DemoBootstrapService.Accounts(admin,adminPassword,tester,testerPassword),catalog);
     }catch(Exception invalid){throw new IllegalStateException("V2 demo bootstrap failed; check isolated account policy and approved catalog configuration");}
   };
 }
}
