package vn.acq.simulator.transaction;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import vn.acq.simulator.cardinput.CardInputService;
import vn.acq.simulator.common.exception.ApiException;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class RetailFlowTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"task09-stable-source-test-secret-at-least32");r.add("acq.bootstrap-password",()->"Task09Only123!");
    }
    @Autowired ExecutionService service;@Autowired ExecutionWorker worker;@Autowired CardInputService cards;
    @Autowired JdbcTemplate db;@Autowired ObjectMapper json;@Autowired MockMvc mvc;
    @Autowired RetailHandler handler;@Autowired vn.acq.simulator.transaction.port.ExecutionTransport transport;
    @Autowired vn.acq.simulator.napas.connection.PersistentNapasConnection connections;
    final UUID user=UUID.fromString("10000000-0000-0000-0000-000000000002"),source=UUID.fromString("20000000-0000-0000-0000-000000000101"),pos=UUID.fromString("40000000-0000-0000-0000-000000000101");
    @AfterEach void cleanQueue(){db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE delivery_status='ACCEPTED'");}
    @SuppressWarnings("unchecked") Map<String,Object> settings()throws Exception{
        try(var in=getClass().getResourceAsStream("/integration/fixtures/retail/source-demo.json")){return json.readValue(in,Map.class);}
    }
    UUID bind(Map<String,Object> settings)throws Exception{
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES (?,'50000000-0000-0000-0000-000000000004','MOCK',?,?::jsonb,'10000000-0000-0000-0000-000000000001')",id,1000+db.queryForObject("SELECT count(*) FROM connection_versions",Integer.class),json.writeValueAsString(settings));
        db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",id);return id;
    }
    ExecutionService.Create request(String amount,String currency){
        UUID card=(UUID)cards.prepare(user,new CardInputService.Input("MOCK","RETAIL",pos,"MAGSTRIPE_FIXTURE",source,null,null,"NO_PIN")).get("cardInputId");
        return new ExecutionService.Create("MOCK","RETAIL",null,pos,amount,currency,null,null,card);
    }
    UUID submit(String amount){return service.create(user,UUID.randomUUID().toString(),request(amount,"VND")).id();}
    static void await(BooleanSupplier condition)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!condition.getAsBoolean()&&System.nanoTime()<until)Thread.sleep(10);
        assertThat(condition.getAsBoolean()).as("bounded lifecycle transition").isTrue();
    }
    static byte[] ascii(String value){return value.getBytes(StandardCharsets.US_ASCII);}
    static String readFrame(Socket socket)throws Exception{
        var in=socket.getInputStream();var header=in.readNBytes(4);assertThat(header).hasSize(4);
        int n=Integer.parseInt(new String(header,StandardCharsets.US_ASCII));var body=in.readNBytes(n);assertThat(body).hasSize(n);return new String(body,StandardCharsets.US_ASCII);
    }
    static void writeFrame(Socket socket,String body)throws Exception{socket.getOutputStream().write(ascii(String.format(Locale.ROOT,"%04d",body.length())+body));socket.getOutputStream().flush();}
    // Oracle tự viết: không gọi codec/profile production, timestamp và reference là các giá trị duy nhất động.
    static Map<String,String> assertRequest(String body){
        assertThat(body.substring(0,36)).isEqualTo("0200F23C448128E080000000000000000000");
        assertThat(body.substring(36,72).equals("169999990000000014000000000000000100")).as("synthetic source card/amount bytes").isTrue();
        String date=body.substring(72,82),stan=body.substring(82,88),local=body.substring(88,94),day=body.substring(94,98);
        String rrn=body.substring(155,167);
        assertThat(body.equals("0200F23C448128E080000000000000000000169999990000000014000000000000000100"+date+stan+local+day+
            "301259990220006999999349999990000000014=30121010000000001"+rrn+"00010001SIMMER000000001DEMO LOCATION                           704")).as("independent complete source demo request bytes").isTrue();
        return Map.of("date",date,"stan",stan,"local",local,"day",day,"rrn",rrn);
    }
    static String response(Map<String,String> f,String rc){
        return "0210FABA40010E80C0020000000004000000"+"169999990000000014000000000000000100000000000200"+
            f.get("date")+"20000000"+f.get("stan")+f.get("local")+f.get("day")+"1104599906999999"+f.get("rrn")+"DEMO01"+rc+"00010001704840"+"011UPSTREAMREF010";
    }
    static String withoutAuthorization(Map<String,String> fields,String rc){return response(fields,rc).replace("FABA40010E80C002","FABA40010A80C002").replace("DEMO01"+rc,rc);}
    @Test void retailApproved()throws Exception{
        try(var server=new ServerSocket(0);var peer=Executors.newSingleThreadExecutor()){
            server.setSoTimeout(3000);var config=settings();config.put("port",server.getLocalPort());UUID version=bind(config);
            String key=UUID.randomUUID().toString();var command=request("100","VND");UUID id=service.create(user,key,command).id();
            bind(settings());
            AtomicInteger sentCount=new AtomicInteger();CountDownLatch release=new CountDownLatch(1);
            var observed=peer.submit(()->{try(var socket=server.accept()){
                socket.setSoTimeout(3000);var fields=assertRequest(readFrame(socket));sentCount.incrementAndGet();
                var row=db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",id);
                assertThat(row.get("request_snapshot")).isNotNull();assertThat(row.get("correlation_data").toString()).contains("SOURCE_DEMONSTRATION_V1");
                assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isOne();
                writeFrame(socket,response(fields,"D0"));release.await(5,TimeUnit.SECONDS);return true;
            }});
            try{
                assertThatCode(worker::processNext).doesNotThrowAnyException();
                await(()->observed.isDone()||"RESPONSE_RECEIVED".equals(db.queryForObject("SELECT delivery_status FROM transaction_executions WHERE id=?",String.class,id))||"FAILED_NOT_SENT".equals(db.queryForObject("SELECT delivery_status FROM transaction_executions WHERE id=?",String.class,id)));
                if(observed.isDone())observed.get();
                assertThat(service.detail(id,user,false).get("businessOutcome")).isEqualTo("APPROVED");
                assertThat(service.create(user,key,command).id()).isEqualTo(id);worker.processNext();
                assertThat(sentCount).hasValue(1);
                assertThat(db.queryForObject("SELECT connection_version_id FROM transaction_executions WHERE id=?",UUID.class,id)).isEqualTo(version);
                assertThat(db.queryForList("SELECT redacted_fields::text AS data FROM messages WHERE execution_id=?",id).toString()+db.queryForList("SELECT details::text AS data FROM transaction_events WHERE execution_id=?",id))
                    .doesNotContain("9999990000000014","30121010000000001");
                String persisted=db.queryForObject("SELECT correlation_data::text FROM transaction_executions WHERE id=?",String.class,id);
                assertThat(persisted).doesNotContain("9999990000000014","30121010000000001");
                String token=json.readTree(mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{\"username\":\"tester\",\"password\":\"Task09Only123!\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
                String detail=mvc.perform(get("/api/v1/executions/"+id).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                assertThat(detail).contains("APPROVED","D0").doesNotContain("9999990000000014","30121010000000001");
            }finally{release.countDown();}
            assertThat(observed.get(5,TimeUnit.SECONDS)).isTrue();
        }
    }
    @Test void invalidAmountNeverSent()throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());bind(config);
            long before=db.queryForObject("SELECT count(*) FROM transaction_executions",Long.class);
            assertThatThrownBy(()->submit("0")).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("INVALID_AMOUNT"));
            assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions",Long.class)).isEqualTo(before);
            server.setSoTimeout(100);assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);
        }
    }
    @ParameterizedTest @ValueSource(strings={"requiresPin","requiresMac","conditions","dialect","framing","demonstrationPolicy","acquiringInstitutionId","EXTERNAL"})
    @SuppressWarnings("unchecked") void unresolvedContractOrRequiredSecurityNeverWrites(String field)throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());
            if(field.equals("EXTERNAL"))config.put("connector","SOURCE_RETAIL_EXTERNAL_V1");
            else if(field.startsWith("requires")){
                config.put(field,true);
                if(field.equals("requiresPin"))((Map<String,Object>)config.get("conditions")).put("52","APPLIES");
            }else config.remove(field);
            bind(config);UUID id=submit("100");assertThatCode(worker::processNext).doesNotThrowAnyException();
            assertThat(service.detail(id,user,false).get("deliveryStatus")).isEqualTo("FAILED_NOT_SENT");
            assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isZero();
            server.setSoTimeout(100);assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);
        }
    }
    @Test void configuredSourceCannotUseLegacySourceOrWrongCurrencyOrInactivePos()throws Exception{
        bind(settings());
        var options=cards.options("MOCK","RETAIL",pos);
        assertThat(options.get("scenarioControl")).isEqualTo("SOURCE_DEMONSTRATION_PEER");
        assertThat(((List<?>)options.get("captureModes")).toString()).contains("MANUAL_PAN", "allowed=false");
        assertThatThrownBy(()->service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","RETAIL",source,pos,"100","VND",null,null)))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("SOURCE_RETAIL_CARD_REQUIRED"));
        assertThatThrownBy(()->service.create(user,UUID.randomUUID().toString(),request("100","USD"))).isInstanceOf(ApiException.class);
        UUID card=request("100","VND").cardInputId();
        try{
            db.update("UPDATE terminals SET active=false WHERE id=?",pos);
            assertThatThrownBy(()->service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","RETAIL",null,pos,"100","VND",null,null,card))).isInstanceOf(ApiException.class);
        }finally{db.update("UPDATE terminals SET active=true WHERE id=?",pos);}
    }
    @Test void invalidSourceBindingCannotDisableWorkerStartup()throws Exception{
        var config=settings();config.remove("conditions");UUID version=bind(config);
        assertThatCode(worker::recover).doesNotThrowAnyException();
        assertThat(connections.demonstrationReady(version)).isFalse();
    }
    @Test void completeExternalMetadataStillCannotPrepareFinancialWrite()throws Exception{
        var config=settings();bind(config);UUID id=submit("100");var row=db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",id);
        @SuppressWarnings("unchecked") var snapshot=(Map<String,Object>)service.decode(row.get("request_snapshot"));
        var framing=new vn.acq.simulator.contract.BindingProfile.Framing("ASCII_DECIMAL",4,false,false,"","US-ASCII","ASCII_HEX",9999);
        var security=new vn.acq.simulator.contract.BindingProfile.Security("synthetic-transport-ref","synthetic-provider-ref","synthetic-security-approval-ref");
        var leg=new vn.acq.simulator.contract.BindingProfile.Leg("synthetic-peer",vn.acq.simulator.contract.BindingProfile.TcpRole.CLIENT,
            new vn.acq.simulator.contract.BindingProfile.Endpoint("10.17.0.10",18001),new vn.acq.simulator.contract.BindingProfile.Endpoint("10.17.0.11",18002),
            framing,new vn.acq.simulator.contract.BindingProfile.Timeouts(1000,3000,15000),security,"synthetic-adapter-ref","synthetic-dialect-ref","synthetic-network-ref","synthetic-correlation-ref");
        var binding=new vn.acq.simulator.contract.BindingProfile("synthetic-binding","1",true,leg,leg,"synthetic-rc-ref","synthetic-vector-ref","synthetic-approval-ref");
        assertThat(new vn.acq.simulator.contract.ContractValidator().validateContract(binding).readiness()).isEqualTo(vn.acq.simulator.contract.ContractValidator.Readiness.READY);
        config.put("connector","SOURCE_RETAIL_EXTERNAL_V1");
        assertThatThrownBy(()->handler.prepareRetail(config,row,snapshot,1,Instant.now(),binding)).hasMessage("EXTERNAL_RUNTIME_UNVERIFIED");
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isZero();
    }
    @Test void amountIsNotScaledTwiceAndUtcAndLocalDatesUseSameInstant()throws Exception{
        var config=settings();bind(config);UUID id=submit("100");var row=db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",id);
        @SuppressWarnings("unchecked") var snapshot=(Map<String,Object>)service.decode(row.get("request_snapshot"));
        var prepared=handler.prepareRetail(config,row,snapshot,999999,Instant.parse("2026-11-03T20:00:01Z"));
        var fields=(Map<?,?>)((Map<?,?>)prepared.get("trace")).get("fields");
        assertThat(fields.get("4")).isEqualTo("000000000100");assertThat(fields.get("7")).isEqualTo("1103200001");
        assertThat(fields.get("11")).isEqualTo("999999");assertThat(fields.get("12")).isEqualTo("030001");assertThat(fields.get("13")).isEqualTo("1104");
        assertThat(fields.get("49")).isEqualTo("704");assertThat(json.writeValueAsString(prepared)).doesNotContain("9999990000000014","30121010000000001");
        assertThatThrownBy(()->handler.prepareRetail(config,row,snapshot,1000000,Instant.now())).hasMessageContaining("SOURCE_RETAIL_RANGE");
    }
    @Test @SuppressWarnings("unchecked") void signonPolicyGatesFinancialWriteOnTheActualSession()throws Exception{
        try(var server=new ServerSocket(0);var peer=Executors.newSingleThreadExecutor()){
            var config=settings();config.put("port",server.getLocalPort());((Map<String,Object>)config.get("demonstrationPolicy")).put("signonRequired",true);UUID version=bind(config);
            transport.connect(version,config,worker);server.setSoTimeout(3000);
            try(var socket=server.accept()){
                socket.setSoTimeout(100);UUID blocked=submit("100");worker.processNext();
                assertThat(service.detail(blocked,user,false).get("deliveryStatus")).isEqualTo("FAILED_NOT_SENT");
                assertThatThrownBy(()->socket.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
                assertThat(connections.sendManagement(version,vn.acq.simulator.iso8583.IsoMessage.text("0800",Map.of(7,"1103010203",11,"123456",32,"999999",70,"001"),true)).state()).isEqualTo(vn.acq.simulator.transport.TcpConnectionManager.WriteState.WRITTEN);
                assertThat(readFrame(socket)).isEqualTo("080082200001000000000400000000000000110301020312345606999999001");
                writeFrame(socket,"081082200001020000000400000000000000110301020312345606999999N0001");
                // Reader xử lý sign-on trước financial write; không cấp lại execution bị chặn.
                await(()->connections.demonstrationReady(version));
                UUID id=submit("100");worker.processNext();socket.setSoTimeout(3000);var fields=assertRequest(readFrame(socket));writeFrame(socket,response(fields,"D0"));
                await(()->"RESPONSE_RECEIVED".equals(service.detail(id,user,false).get("deliveryStatus")));
                assertThat(service.detail(id,user,false).get("businessOutcome")).isEqualTo("APPROVED");
                assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,blocked)).isZero();
            }
        }
    }
    @ParameterizedTest @ValueSource(strings={"D5","Z9"})
    void suppliedDemoDeclineAndUnmappedRcAreDistinctFromSourceApproval(String code)throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());bind(config);
            UUID id=submit("100");worker.processNext();server.setSoTimeout(3000);
            try(var socket=server.accept()){
                socket.setSoTimeout(3000);var fields=assertRequest(readFrame(socket));
                writeFrame(socket,withoutAuthorization(fields,code));
                await(()->db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=?",Integer.class,id)==1);
                var detail=service.detail(id,user,false);
                if(code.equals("D5")){assertThat(detail.get("responseCode")).isEqualTo(code);assertThat(detail.get("businessOutcome")).isEqualTo("DECLINED");}
                else{
                    assertThat(detail.get("responseCode")).isNull();
                    assertThat(detail.get("businessOutcome")).isEqualTo("UNKNOWN");
                    assertThat(detail.get("deliveryStatus")).isEqualTo("WAITING_RESPONSE");
                    assertThat(db.queryForObject("SELECT result FROM message_processing_events WHERE execution_id=?",String.class,id)).isEqualTo("INVALID");
                    assertThat(db.queryForObject("SELECT redacted_fields->'fields'->>'39' FROM messages WHERE execution_id=? AND direction='INBOUND'",String.class,id)).isEqualTo(code);
                    writeFrame(socket,response(fields,code));
                    await(()->db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=? AND result='INVALID'",Integer.class,id)==2);
                    assertThat(service.detail(id,user,false).get("businessOutcome")).isEqualTo("UNKNOWN");
                }
                worker.processNext();assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isOne();
            }
        }
    }
    @ParameterizedTest @ValueSource(strings={"APPLIES","NOT_APPLICABLE"}) @SuppressWarnings("unchecked")
    void oneBindingAcceptsApprovedWithAuthorizationAndDeclinedWithoutAuthorization(String legacyCondition)throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());((Map<String,Object>)config.get("conditions")).put("38",legacyCondition);UUID version=bind(config);
            UUID approved=submit("100");worker.processNext();server.setSoTimeout(3000);
            try(var socket=server.accept()){
                String approvedContext=db.queryForObject("SELECT correlation_data::text FROM transaction_executions WHERE id=?",String.class,approved);
                assertThat(json.readTree(approvedContext).path("verification").path("conditions").path("38").asText()).isEqualTo("UNRESOLVED");
                assertThat(json.readTree(approvedContext).path("demonstrationResponsePolicy").path("responseOutcomes").path("D0").asText()).isEqualTo("APPROVED");
                socket.setSoTimeout(3000);writeFrame(socket,response(assertRequest(readFrame(socket)),"D0"));
                await(()->"RESPONSE_RECEIVED".equals(service.detail(approved,user,false).get("deliveryStatus")));
                UUID declined=submit("100");worker.processNext();
                String declinedContext=db.queryForObject("SELECT correlation_data::text FROM transaction_executions WHERE id=?",String.class,declined);
                writeFrame(socket,withoutAuthorization(assertRequest(readFrame(socket)),"D5"));
                await(()->db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=?",Integer.class,declined)==1);
                assertThat(service.detail(approved,user,false).get("businessOutcome")).isEqualTo("APPROVED");
                assertThat(service.detail(declined,user,false).get("businessOutcome")).isEqualTo("DECLINED");
                for(UUID id:List.of(approved,declined))assertThat(db.queryForObject("SELECT connection_version_id FROM transaction_executions WHERE id=?",UUID.class,id)).isEqualTo(version);
                assertThat(db.queryForObject("SELECT correlation_data::text FROM transaction_executions WHERE id=?",String.class,approved)).isEqualTo(approvedContext);
                assertThat(db.queryForObject("SELECT correlation_data::text FROM transaction_executions WHERE id=?",String.class,declined)).isEqualTo(declinedContext);
                server.setSoTimeout(100);assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);
            }
        }
    }
    @ParameterizedTest @ValueSource(strings={"D0","D5"})
    void responsePolicyRequiresApprovalAuthorizationAndRejectsDeclineAuthorization(String code)throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());bind(config);UUID id=submit("100");worker.processNext();server.setSoTimeout(3000);
            try(var socket=server.accept()){
                socket.setSoTimeout(3000);var fields=assertRequest(readFrame(socket));
                writeFrame(socket,code.equals("D0")?withoutAuthorization(fields,code):response(fields,code));
                await(()->db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=?",Integer.class,id)==1);
                assertThat(db.queryForObject("SELECT result FROM message_processing_events WHERE execution_id=?",String.class,id)).isEqualTo("INVALID");
                assertThat(service.detail(id,user,false).get("businessOutcome")).isEqualTo("UNKNOWN");
                writeFrame(socket,code.equals("D0")?response(fields,code):withoutAuthorization(fields,code));
                await(()->"RESPONSE_RECEIVED".equals(service.detail(id,user,false).get("deliveryStatus")));
                assertThat(service.detail(id,user,false).get("businessOutcome")).isEqualTo(code.equals("D0")?"APPROVED":"DECLINED");
            }
        }
    }
    @ParameterizedTest @ValueSource(strings={"0.5","4294967296","-4294967296","-1","1e-400","\"0\"","null","true","{}"})
    void malformedTerminalExponentCannotCreateIntentOrSend(String exponent)throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());bind(config);
            String original=db.queryForObject("SELECT defaults::text FROM terminals WHERE id=?",String.class,pos);
            long intents=db.queryForObject("SELECT count(*) FROM transaction_executions",Long.class),sends=db.queryForObject("SELECT count(*) FROM send_attempts",Long.class);
            try{
                db.update("UPDATE terminals SET defaults=jsonb_set(defaults,'{minorUnits}',?::jsonb) WHERE id=?",exponent,pos);
                assertThatThrownBy(()->submit("100")).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("SOURCE_RETAIL_CURRENCY_CONFIGURATION"));
                worker.processNext();
                assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions",Long.class)).isEqualTo(intents);
                assertThat(db.queryForObject("SELECT count(*) FROM send_attempts",Long.class)).isEqualTo(sends);
                server.setSoTimeout(100);assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);
            }finally{db.update("UPDATE terminals SET defaults=?::jsonb WHERE id=?",original,pos);}
        }
    }
    @Test void changedEchoIsJournalledWithoutApplyingUntilValidResponse()throws Exception{
        try(var server=new ServerSocket(0)){
            var config=settings();config.put("port",server.getLocalPort());UUID version=bind(config);UUID id=submit("100");worker.processNext();server.setSoTimeout(3000);
            try(var socket=server.accept()){
                socket.setSoTimeout(3000);var fields=assertRequest(readFrame(socket));
                writeFrame(socket,response(fields,"D0").replace("000000000100","000000000999"));
                await(()->db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=? AND result='INVALID'",Integer.class,id)==1);
                assertThat(service.detail(id,user,false).get("businessOutcome")).isEqualTo("UNKNOWN");
                writeFrame(socket,response(fields,"D0"));
                await(()->"APPROVED".equals(service.detail(id,user,false).get("businessOutcome")));
                assertThat(db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=? AND result='APPLIED'",Integer.class,id)).isOne();
            }
        }
    }
}
