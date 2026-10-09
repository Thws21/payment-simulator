package vn.acq.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AcqApplication {
    public static void main(String[] args) {
        SpringApplication.run(AcqApplication.class, args);
    }
}
