package vn.acq.simulator.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.acq.simulator.transaction.ExecutionService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false",webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"catalog-test-secret-with-at-least-32-bytes");r.add("acq.bootstrap-password",()->"CatalogOnly123!");
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired ExecutionService executions;
    @Autowired vn.acq.simulator.cardinput.CardInputService cards;
    ExecutionService.Create request(UUID actor,String type,UUID terminal,String amount){
        UUID input=(UUID)cards.prepare(actor,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK",type,terminal,"MAGSTRIPE_FIXTURE",CARD,null,null,"NO_PIN")).get("cardInputId");
        return new ExecutionService.Create("MOCK",type,null,terminal,amount,"VND",null,null,input);
    }
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    static final UUID ACTOR=UUID.fromString("10000000-0000-0000-0000-000000000002");
    static final UUID ADMIN=UUID.fromString("10000000-0000-0000-0000-000000000001");
    static final UUID CARD=UUID.fromString("20000000-0000-0000-0000-000000000101");
    static final UUID POS=UUID.fromString("40000000-0000-0000-0000-000000000101");

    @Test void atmRoutesArePublicSpaPagesAndMobileIsNotForwarded() throws Exception {
        for(String path:java.util.List.of("/atm","/atm/cash","/atm/balance","/atm/mini-statement"))
            mvc.perform(get(path)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        mvc.perform(get("/mobile/retail")).andExpect(status().isNotFound());
        var response=java.net.http.HttpClient.newHttpClient().send(
            java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/mobile/retail")).GET().build(),
            java.net.http.HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test @Transactional void historyFiltersSavedTerminalTypeBeforeCountingAndPaging() throws Exception {
        UUID atm=UUID.fromString("40000000-0000-0000-0000-000000000012");
        UUID posId=executions.create(ACTOR,UUID.randomUUID().toString(),request(ACTOR,"BALANCE_INQUIRY",POS,null)).id();
        UUID atmId=executions.create(ACTOR,UUID.randomUUID().toString(),request(ACTOR,"BALANCE_INQUIRY",atm,null)).id();
        db.update("UPDATE terminals SET active=false WHERE id=?",atm);
        mvc.perform(get("/api/v1/executions").param("transactionType","BALANCE_INQUIRY").with(jwt().jwt(j->j.subject(ACTOR.toString()).claim("role","TESTER"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        for(String terminalType:java.util.List.of("POS","ATM")) {
            String expected=("POS".equals(terminalType)?posId:atmId).toString();
            mvc.perform(get("/api/v1/executions").param("transactionType","BALANCE_INQUIRY").param("terminalType",terminalType).param("size","1")
                .with(jwt().jwt(j->j.subject(ACTOR.toString()).claim("role","TESTER"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[0].executionId").value(expected));
        }
        mvc.perform(get("/api/v1/executions").param("terminalType","MOBILE").with(jwt().jwt(j->j.subject(ACTOR.toString()))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("INVALID_FILTER"));
    }

    @Test @Transactional void sourceDemoAdvertisesTheImplementedMagstripeCapability()throws Exception{
        java.util.Map<String,Object> settings;
        try(var in=getClass().getResourceAsStream("/integration/fixtures/retail/source-demo.json")){settings=json.readValue(in,new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String,Object>>(){});}
        UUID version=UUID.randomUUID();
        db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES (?,'50000000-0000-0000-0000-000000000004','MOCK',8888,?::jsonb,?)",version,json.writeValueAsString(settings),ADMIN);
        db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id='70000000-0000-0000-0000-000000000005' WHERE environment='MOCK' AND transaction_type='RETAIL'",version);
        JsonNode retail=capability(json.readTree(catalog("MOCK")),"RETAIL","POS");
        assertThat(retail.path("available").asBoolean()).isTrue();assertThat(retail.path("sourceMode").asText()).isEqualTo("MAGSTRIPE_FIXTURE");
        assertThat(retail.path("cardIds").toString()).contains(CARD.toString());
        settings.remove("logicalPeerId");UUID invalid=UUID.randomUUID();
        db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES (?,'50000000-0000-0000-0000-000000000004','MOCK',8889,?::jsonb,?)",invalid,json.writeValueAsString(settings),ADMIN);
        db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",invalid);
        assertThat(capability(json.readTree(catalog("MOCK")),"RETAIL","POS").path("available").asBoolean()).isFalse();
    }

    String catalog(String environment) throws Exception {
        return mvc.perform(get("/api/v1/catalog").param("environment",environment).with(jwt().jwt(j->j.subject(ACTOR.toString()).claim("role","TESTER"))))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString();
    }
    JsonNode capability(JsonNode result,String type,String terminalType){
        for(JsonNode c:result.path("capabilities"))if(type.equals(c.path("transactionType").asText())&&terminalType.equals(c.path("terminalType").asText()))return c;
        throw new AssertionError("Missing capability: "+type+"/"+terminalType);
    }
    @Test void catalogContainsOnlyMaskedCardReferencesAndConfiguredCurrency() throws Exception {
        // Nguồn fixture độc lập: PAYMENT-V1/V6, V7; không dùng DTO implementation làm expected.
        String response=catalog("MOCK");JsonNode result=json.readTree(response);
        assertThat(result.path("mode").asText()).isEqualTo("TCP_LAB");
        assertThat(result.path("currencies").get(0).path("code").asText()).isEqualTo("VND");
        assertThat(result.path("currencies").get(0).path("minorUnits").asInt()).isZero();
        JsonNode card=null,terminal=null;
        for(JsonNode item:result.path("cards"))if(CARD.toString().equals(item.path("id").asText()))card=item;
        for(JsonNode item:result.path("terminals"))if(POS.toString().equals(item.path("id").asText()))terminal=item;
        assertThat(card).isNotNull();assertThat(card.path("maskedIdentifier").asText()).matches("\\*+[0-9]{4}");
        assertThat(terminal).isNotNull();assertThat(terminal.path("merchantId").asText()).isEqualTo("30000000-0000-0000-0000-000000000101");
        assertThat(terminal.path("merchantCommunicationCode").asText()).isNotBlank();
        assertThat(response).doesNotContain("credential_ref","credentialRef","encrypted_payload","encryptedPayload","secret_ref","secretRef","track2","pinBlock","9999990000000014");
        JsonNode retail=capability(result,"RETAIL","POS");
        assertThat(retail.path("available").asBoolean()).isTrue();
        assertThat(retail.path("securityMode").asText()).isEqualTo("NO_PIN_NO_MAC_LAB");
        assertThat(capability(result,"BALANCE_INQUIRY","POS").path("amountRequired").asBoolean()).isFalse();
        assertThat(capability(result,"CASH","ATM").path("amountRequired").asBoolean()).isTrue();
        assertThat(capability(result,"MINI_STATEMENT","ATM").path("reasonCode").asText()).isEqualTo("NOT_IMPLEMENTED");
    }
    @Test void missingExternalContractRemainsBlockedWithoutExposingProviderConfiguration() throws Exception {
        JsonNode result=json.readTree(catalog("WAY4"));
        assertThat(result.path("mode").asText()).isEqualTo("EXTERNAL_BLOCKED");
        for(JsonNode capability:result.path("capabilities")){
            assertThat(capability.path("available").asBoolean()).isFalse();
            assertThat(capability.path("reasonCode").asText()).isNotBlank();
        }
        assertThat(result.path("cards")).isEmpty();
    }
    @Test void pinOrMacRequiredLabIsBlockedAndDoesNotAdvertiseNoPin() throws Exception {
        String previous=db.queryForObject("SELECT connection_version_id::text FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'",String.class);
        UUID profile=UUID.randomUUID(),version=UUID.randomUUID();
        db.update("INSERT INTO connection_profiles(id,environment,code,name) VALUES (?,'MOCK',?,'Security required fixture')",profile,"CATALOG-"+profile);
        db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,secret_ref,created_by) VALUES (?,?,'MOCK',1,?::jsonb,'provider-secret-canary',?)",version,profile,"{\"connector\":\"ACQ_ISO8583_LAB_V1\",\"requiresPin\":true,\"requiresMac\":true}",ADMIN);
        try{
            db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",version);
            String response=catalog("MOCK");JsonNode retail=capability(json.readTree(response),"RETAIL","POS");
            assertThat(retail.path("available").asBoolean()).isFalse();
            assertThat(retail.path("reasonCode").asText()).isEqualTo("SECURITY_PROVIDER_REQUIRED");
            assertThat(retail.path("securityMode").asText()).isEqualTo("UNAVAILABLE");
            assertThat(response).doesNotContain("provider-secret-canary");
        }finally{
            db.update("UPDATE active_configuration_bindings SET connection_version_id=?::uuid WHERE environment='MOCK' AND transaction_type='RETAIL'",previous);
        }
    }
    @Test void catalogAndLegacyClientsRemaskIdentifiersInsteadOfTrustingStoredDisplayValue() throws Exception {
        String before=db.queryForObject("SELECT masked_identifier FROM test_profiles WHERE id=?",String.class,CARD);
        try{
            db.update("UPDATE test_profiles SET masked_identifier='9999990000000014' WHERE id=?",CARD);
            assertThat(catalog("MOCK")).doesNotContain("9999990000000014").contains("****0014");
            for(String path:new String[]{"/api/v1/master-data/profiles","/api/v1/master-data/card-options"}){
                String body=mvc.perform(get(path).param("environment","MOCK").param("transactionType","RETAIL").param("terminalId",POS.toString())
                    .with(jwt().jwt(j->j.subject(ACTOR.toString())))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                assertThat(body).doesNotContain("9999990000000014").contains("****0014");
            }
        }finally{db.update("UPDATE test_profiles SET masked_identifier=? WHERE id=?",before,CARD);}
    }
    @Test void isoLabAdvertisesOnlyProviderBackedCardsWithExplicitSecurityException() throws Exception {
        var before=db.queryForMap("SELECT connection_version_id,message_template_version_id FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'");
        try{
            db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000012',message_template_version_id='70000000-0000-0000-0000-000000000012' WHERE environment='MOCK' AND transaction_type='RETAIL'");
            JsonNode retail=capability(json.readTree(catalog("MOCK")),"RETAIL","POS");
            assertThat(retail.path("available").asBoolean()).isTrue();
            assertThat(retail.path("securityMode").asText()).isEqualTo("NO_PIN_NO_MAC_LAB");
            assertThat(retail.path("sourceMode").asText()).isEqualTo("MAGSTRIPE_FIXTURE");
            assertThat(retail.path("cardIds").toString()).contains(CARD.toString()).doesNotContain("20000000-0000-0000-0000-000000000001");
            assertThat(retail.path("terminalIds").toString()).contains(POS.toString()).doesNotContain("40000000-0000-0000-0000-000000000001");
        }finally{
            db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",before.get("connection_version_id"),before.get("message_template_version_id"));
        }
    }
    @Test void anonymousAndDisabledActorsCannotReadCatalog() throws Exception {
        mvc.perform(get("/api/v1/catalog").param("environment","MOCK")).andExpect(status().isUnauthorized());
        db.update("UPDATE app_users SET active=false WHERE id=?",ACTOR);
        try{mvc.perform(get("/api/v1/catalog").param("environment","MOCK").with(jwt().jwt(j->j.subject(ACTOR.toString())))).andExpect(status().isUnauthorized());}
        finally{db.update("UPDATE app_users SET active=true WHERE id=?",ACTOR);}
    }
    UUID singleIsoTerminal(String type,String terminalType){
        UUID terminal="POS".equals(terminalType)?POS:UUID.fromString("40000000-0000-0000-0000-000000000012");
        UUID template=UUID.fromString("CASH".equals(type)?"70000000-0000-0000-0000-000000000013":"70000000-0000-0000-0000-000000000014");
        db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000012',message_template_version_id=? WHERE environment='MOCK' AND transaction_type=?",template,type);
        db.update("UPDATE terminals SET active=(id=?) WHERE environment='MOCK'",terminal);
        return terminal;
    }
    static Stream<Arguments> invalidIsoIdentifiers(){
        return Stream.of(new String[]{"CASH","ATM"},new String[]{"BALANCE_INQUIRY","ATM"},new String[]{"BALANCE_INQUIRY","POS"})
            .flatMap(context->Stream.of(
                Arguments.of(context[0],context[1],"TID","É1234567"),
                Arguments.of(context[0],context[1],"TID","A123456\n"),
                Arguments.of(context[0],context[1],"ACCEPTOR","É12345678901234"),
                Arguments.of(context[0],context[1],"ACCEPTOR","A1234567890123\t")));
    }
    @ParameterizedTest
    @MethodSource("invalidIsoIdentifiers")
    @Transactional
    void isoCashAndBalanceExcludeNonPrintableAsciiIdentifiers(String type,String terminalType,String field,String invalid) throws Exception {
        UUID terminal=singleIsoTerminal(type,terminalType);
        // Đúng 8/15 ký tự nhưng không phải 8/15 byte ASCII in được theo validator tiếp nhận.
        assertThat(invalid).hasSize("TID".equals(field)?8:15);
        if("TID".equals(field))db.update("UPDATE terminals SET communication_code=? WHERE id=?",invalid,terminal);
        else if("ATM".equals(terminalType))db.update("UPDATE terminals SET acceptor_communication_code=? WHERE id=?",invalid,terminal);
        else db.update("UPDATE merchants SET communication_code=? WHERE id=(SELECT merchant_id FROM terminals WHERE id=?)",invalid,terminal);
        JsonNode selected=capability(json.readTree(catalog("MOCK")),type,terminalType);
        assertThat(selected.path("terminalIds")).isEmpty();
        assertThat(selected.path("available").asBoolean()).isFalse();
        assertThat(selected.path("reasonCode").asText()).isEqualTo("TERMINAL_UNAVAILABLE");
        mvc.perform(get("/api/v1/master-data/terminals").param("environment","MOCK").param("transactionType",type)
            .with(jwt().jwt(j->j.subject(ACTOR.toString())))).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }
    @ParameterizedTest
    @CsvSource({"CASH,ATM","BALANCE_INQUIRY,ATM","BALANCE_INQUIRY,POS"})
    @Transactional
    void isoCashAndBalanceKeepValidAsciiTerminalEligible(String type,String terminalType) throws Exception {
        UUID terminal=singleIsoTerminal(type,terminalType);
        JsonNode selected=capability(json.readTree(catalog("MOCK")),type,terminalType);
        assertThat(selected.path("available").asBoolean()).isTrue();
        assertThat(selected.path("terminalIds")).hasSize(1);
        assertThat(selected.path("terminalIds").get(0).asText()).isEqualTo(terminal.toString());
        mvc.perform(get("/api/v1/master-data/terminals").param("environment","MOCK").param("transactionType",type)
            .with(jwt().jwt(j->j.subject(ACTOR.toString())))).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(terminal.toString()))
            .andExpect(jsonPath("$[0].communicationCode").isString()).andExpect(jsonPath("$[0].terminalType").value(terminalType));
    }
    @Test void otherActorReadIsDeniedEvenWhenJwtStillClaimsAdmin() throws Exception {
        UUID owner=UUID.randomUUID();
        db.update("INSERT INTO app_users(id,username,password_hash,role) VALUES (?,?,'unused','TESTER')",owner,"owner-"+owner);
        UUID id=executions.create(owner,UUID.randomUUID().toString(),request(owner,"RETAIL",POS,"12345")).id();
        mvc.perform(get("/api/v1/executions/"+id).with(jwt().jwt(j->j.subject(ACTOR.toString()).claim("role","ADMIN"))))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("EXECUTION_NOT_FOUND"));
        mvc.perform(get("/api/v1/executions").with(jwt().jwt(j->j.subject(ACTOR.toString()).claim("role","ADMIN"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[?(@.executionId == '"+id+"')]").isEmpty());
        mvc.perform(get("/api/v1/executions/"+id).with(jwt().jwt(j->j.subject(owner.toString()).claim("role","TESTER"))))
            .andExpect(status().isOk());
    }
}
