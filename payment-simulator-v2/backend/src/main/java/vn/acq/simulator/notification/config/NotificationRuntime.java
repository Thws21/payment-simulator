package vn.acq.simulator.notification.config;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import vn.acq.simulator.notification.AuthorizedSessionRegistry;
@Configuration(proxyBeanMethods=false)
@EnableScheduling
public class NotificationRuntime {
    private final AuthorizedSessionRegistry sessions;
    public NotificationRuntime(AuthorizedSessionRegistry sessions) {this.sessions=sessions;}
    @Bean public ThreadPoolTaskScheduler taskScheduler() {var scheduler=new ThreadPoolTaskScheduler();scheduler.setPoolSize(4);scheduler.setThreadNamePrefix("acq-v2-schedule-");return scheduler;}
    @Scheduled(fixedDelay=5000) public void expiry() {sessions.sweep();}
    @Scheduled(fixedDelay=30000) public void heartbeat() {sessions.heartbeat();}
}
