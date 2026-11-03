package vn.acq.simulator.transaction;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.port.CardInputResolver;

/** Chỉ dựng dữ liệu công khai; nguồn thẻ rõ không đi qua snapshot lịch sử. */
@Component
public class ExecutionSnapshotBuilder {
    public Map<String,Object> mockBusiness(ExecutionService.Create request,Map<String,Object> profile,Map<String,Object> terminal,
            Map<String,Object> binding,Map<?,?> settings,String scenario){
        var snapshot=new LinkedHashMap<String,Object>();snapshot.put("schemaVersion",2);
        snapshot.put("source",Map.of("profileCode",profile.get("code"),"displayName",profile.get("display_name"),"maskedIdentifier",profile.get("masked_identifier")));
        snapshot.put("terminal",Map.of("code",terminal.get("code"),"name",terminal.get("name"),"type",terminal.get("terminal_type"),"communicationCode",terminal.get("communication_code")));
        if(terminal.get("merchant_code")!=null)snapshot.put("merchant",Map.of("code",terminal.get("merchant_code"),"name",terminal.get("merchant_name"),"communicationCode",terminal.get("merchant_communication_code")));
        else {snapshot.put("operator",Map.of("name",terminal.get("operator_name")));if(terminal.get("acceptor_communication_code")!=null)snapshot.put("merchant",Map.of("communicationCode",terminal.get("acceptor_communication_code")));}
        if(request.amountMinor()!=null)snapshot.put("amount",Map.of("minor",request.amountMinor(),"currency","VND","minorUnits",0));
        snapshot.put("configuration",Map.of("connectionVersionId",binding.get("connection_version_id"),"templateVersionId",binding.get("message_template_version_id"),"connector",settings.get("connector")));
        snapshot.put("simulation",Map.of("scenario",scenario,"policy","MVP_JSON_V1"));return snapshot;
    }
    public Map<String,Object> reversal(Map<String,Object> original,Map<String,Object> originalSnapshot,Map<String,Object> binding,Map<String,Object> policy,String scenario){
        var snapshot=new LinkedHashMap<String,Object>(originalSnapshot);
        snapshot.put("originalExecutionId",original.get("id").toString());
        snapshot.put("configuration",Map.of("connectionVersionId",original.get("connection_version_id"),"templateVersionId",binding.get("message_template_version_id"),"connector",((Map<?,?>)originalSnapshot.get("configuration")).get("connector"),"reversalPolicyVersionId",binding.get("reversal_policy_version_id"),"reversalPolicy",policy));
        if("MOCK_JSON".equals(policy.get("connector")))snapshot.put("simulation",Map.of("scenario",scenario,"policy","MVP_JSON_V1"));else snapshot.remove("simulation");return snapshot;
    }
    public Map<String,Object> retail(ExecutionService.Create request, CardInputResolver.Source prepared,
            Map<String,Object> profile, Map<String,Object> terminal, Map<String,Object> binding,
            Map<?,?> settings) {
        var snapshot=new LinkedHashMap<String,Object>();
        snapshot.put("schemaVersion",1);
        snapshot.put("source",prepared!=null?prepared.snapshot():Map.of(
            "profileCode",profile.get("code"),"displayName",profile.get("display_name"),
            "maskedIdentifier",profile.get("masked_identifier")));
        snapshot.put("terminal",Map.of("code",terminal.get("code"),"name",terminal.get("name"),
            "communicationCode",terminal.get("communication_code"),"type","POS"));
        snapshot.put("merchant",Map.of("code",terminal.get("merchant_code"),"name",terminal.get("merchant_name"),
            "communicationCode",terminal.get("merchant_communication_code")));
        snapshot.put("amount",Map.of("minor",request.amountMinor(),"currency","VND","minorUnits",0));
        snapshot.put("configuration",Map.of("connectionVersionId",binding.get("connection_version_id"),
            "templateVersionId",binding.get("message_template_version_id"),"connector",settings.get("connector")));
        return snapshot;
    }
}
