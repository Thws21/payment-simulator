package vn.acq.simulator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletResponse;
import vn.acq.simulator.auth.service.SessionCookies;
import static org.junit.jupiter.api.Assertions.*;

class SessionCookieProtocolTest {
 @Test void httpRefreshAndLogoutUseOnlyTheConfiguredHttpCookie(){
   new ApplicationContextRunner().withBean(SessionCookies.class).withPropertyValues(
     "server.servlet.session.cookie.name=ACQV2HTTPSESSION","server.servlet.session.cookie.secure=false")
     .run(context->{
       var cookies=context.getBean(SessionCookies.class);var refreshed=new MockHttpServletResponse();cookies.refresh(refreshed,"synthetic-session");
       String header=refreshed.getHeader("Set-Cookie");assertTrue(header.startsWith("ACQV2HTTPSESSION="));assertTrue(header.contains("HttpOnly"));assertFalse(header.contains("Secure"));
       var cleared=new MockHttpServletResponse();cookies.clear(cleared);assertTrue(cleared.getHeader("Set-Cookie").startsWith("ACQV2HTTPSESSION="));assertTrue(cleared.getHeader("Set-Cookie").contains("Max-Age=0"));
     });
 }
 @Test void defaultHttpsNameAndSecureFlagAreRetained(){
   new ApplicationContextRunner().withBean(SessionCookies.class).withPropertyValues("server.servlet.session.cookie.secure=true")
     .run(context->{var response=new MockHttpServletResponse();context.getBean(SessionCookies.class).refresh(response,"synthetic-session");assertTrue(response.getHeader("Set-Cookie").startsWith("ACQV2SESSION="));assertTrue(response.getHeader("Set-Cookie").contains("Secure"));});
 }
}
