package vn.acq.simulator.iso8583;

import java.util.*;
import vn.acq.simulator.contract.BindingProfile;
import vn.acq.simulator.contract.ContractValidator;

// Chỉ mã hóa body theo dialect demo được đặt tên; không chọn framing, RC hay thuật toán bảo mật.
public final class IsoCodec {
    public enum Condition { APPLIES, NOT_APPLICABLE, UNRESOLVED }
    // Caller phải chọn nguồn echo cho từng DE; reversal có thể lấy từ request hoặc 0200/0210 gốc.
    public record ValidationContext(Map<Integer, Condition> conditions, Map<Integer, IsoMessage.Value> echoValues,
            IsoMessage forwardedFrom) {
        public ValidationContext { conditions = Map.copyOf(conditions); echoValues = Map.copyOf(echoValues); }
        public static ValidationContext empty() { return new ValidationContext(Map.of(), Map.of(), null); }
        @Override public String toString() { return "ValidationContext[REDACTED]"; }
    }
    public byte[] encodeDemonstration(IsoMessage message, String profileId, FieldCatalog.Direction direction,
            ValidationContext context, String dialect) {
        var profile = demonstration(profileId, direction, dialect);
        validate(message, profile, direction, context);
        return new NapasCodec(profile.wireDefinitions()).encodeBody(message);
    }
    public IsoMessage decodeDemonstration(byte[] body, String profileId, FieldCatalog.Direction direction,
            ValidationContext context, String dialect) {
        var profile = demonstration(profileId, direction, dialect);
        var message = new NapasCodec(profile.wireDefinitions()).decodeBody(body);
        validate(message, profile, direction, context);
        return message;
    }
    // Các ref đầy đủ mới là metadata; task security/transport phải cung cấp cổng runtime được kiểm chứng.
    public byte[] encodeExternal(IsoMessage message, String profileId, FieldCatalog.Direction direction,
            ValidationContext context, BindingProfile binding) {
        external(profileId, direction, binding);
        throw new CodecException("EXTERNAL_RUNTIME_GATE_REQUIRED", 0, 0);
    }
    public IsoMessage decodeExternal(byte[] body, String profileId, FieldCatalog.Direction direction,
            ValidationContext context, BindingProfile binding) {
        external(profileId, direction, binding);
        throw new CodecException("EXTERNAL_RUNTIME_GATE_REQUIRED", 0, 0);
    }
    private static void external(String profileId, FieldCatalog.Direction direction, BindingProfile binding) {
        FieldCatalog.profile(profileId).mti(direction);
        if (new ContractValidator().validateContract(binding).readiness() != ContractValidator.Readiness.READY)
            throw new CodecException("INTEGRATION_CONTRACT_BLOCKED", 0, 0);
        // Dialect demo không được nâng thành dialect ngoài hệ thống chỉ bằng tên cấu hình.
        if (!FieldCatalog.DEMONSTRATION_DIALECT.equals(binding.acqNapas().dialectRef())
                || !FieldCatalog.DEMONSTRATION_DIALECT.equals(binding.napasWay4().dialectRef()))
            throw new CodecException("UNSUPPORTED_DIALECT", 0, 0);
    }
    private static FieldCatalog.Profile demonstration(String profileId, FieldCatalog.Direction direction, String dialect) {
        var profile = FieldCatalog.profile(profileId); profile.mti(direction);
        if (!FieldCatalog.DEMONSTRATION_DIALECT.equals(dialect) || !dialect.equals(profile.demonstrationDialect()))
            throw new CodecException("UNSUPPORTED_DIALECT", 0, 0);
        if (!"REQUIRED_IN_DEMONSTRATION_ONLY".equals(profile.secondaryBitmapPolicy()))
            throw new CodecException("BITMAP_POLICY_UNRESOLVED", 1, 0);
        return profile;
    }
    private static void validate(IsoMessage message, FieldCatalog.Profile profile, FieldCatalog.Direction direction,
            ValidationContext context) {
        validate(message,profile,direction,context,false);
    }
    // ACQ không quan sát ISS→SW: chỉ kiểm tra envelope/hiện diện kế thừa, adapter kiểm tra HMAC echo đã biết.
    // Không kết luận parity của chặng trước, bảo mật hay outcome; không thay cổng external đang đóng.
    public void validateReceivedDemonstration(IsoMessage message,String profileId,Map<Integer,Condition> conditions){
        var profile=FieldCatalog.profile(profileId);
        var direction=profile.directions().contains(FieldCatalog.Direction.SW_TO_ACQ)?FieldCatalog.Direction.SW_TO_ACQ:FieldCatalog.Direction.SW_TO_MEMBER;
        demonstration(profileId,direction,FieldCatalog.DEMONSTRATION_DIALECT);
        new NapasCodec(profile.wireDefinitions()).encodeBody(message);
        validate(message,profile,direction,new ValidationContext(conditions,Map.of(),null),true);
    }
    private static void validate(IsoMessage message, FieldCatalog.Profile profile, FieldCatalog.Direction direction,
            ValidationContext context,boolean endpoint) {
        Objects.requireNonNull(context);
        if (!profile.mti(direction).equals(message.mti())) throw new CodecException("PROFILE_MTI", 0, 0);
        for (int field : message.fields().keySet())
            if (field < 2 || !profile.fields().containsKey(field)) throw new CodecException("PROFILE_UNKNOWN_FIELD", field, 0);
        // M của DE1 được giữ trong catalog; đây là quyết định vật lý riêng, chỉ cho dialect demo.
        if (!message.secondaryBitmap()) throw new CodecException("SECONDARY_BITMAP_REQUIRED", 1, 4);
        if (!endpoint && "→".equals(profile.primaryBitmap().rule(profile, direction))) {
            var previous = forwarding(context, 0);
            if (!message.fields().keySet().equals(previous.fields().keySet())
                    || message.secondaryBitmap() != previous.secondaryBitmap())
                throw new CodecException("PROFILE_BITMAP_FORWARD", 0, 4);
        }
        for (var element : profile.fields().values()) {
            int field = element.number(); if (field == 1) continue;
            String rule = element.rule(profile, direction);
            // DE48 Mini rỗng chưa có vector chốt; không kết luận dữ liệu sai chỉ từ phân loại M.
            if (profile.id().equals("mini-atm") && field == 48 && !rule.equals("-") && message.fields().get(field) instanceof IsoMessage.Text text
                    && text.value().isEmpty()) throw new CodecException("FIELD_SEMANTICS_UNRESOLVED", field, 0);
            boolean present = message.fields().containsKey(field);
            if(endpoint){
                String inherited=element.inheritedRule(profile,direction);
                presence(message,context,field,switch(inherited){case "ME"->"M";case "CE"->"C";case "OE"->"O";default->inherited;});
                continue;
            }
            if (rule.equals("→")) {
                var previous = forwarding(context, field);
                if (present != previous.fields().containsKey(field)) throw new CodecException("FORWARD_PRESENCE", field, 0);
                if (present && !message.fields().get(field).equals(previous.fields().get(field)))
                    throw new CodecException("PROFILE_FORWARD", field, 0);
                // Giữ ký hiệu → nguồn; nghĩa hiện diện kế thừa từ cột trước, không tự biến O/C thành M.
                presence(message, context, field, element.inheritedRule(profile,direction));
            } else presence(message, context, field, rule);
        }
    }
    private static void presence(IsoMessage message, ValidationContext context, int field, String rule) {
        boolean present = message.fields().containsKey(field);
        switch (rule) {
            case "-" -> { if (present) throw new CodecException("PROFILE_FORBIDDEN", field, 0); }
            case "M", "M+" -> required(message, field);
            case "ME" -> { required(message, field); echo(message, context, field); }
            case "O", "O+" -> { }
            case "OE" -> { if (present) echo(message, context, field); }
            case "C", "C+", "CE" -> {
                Condition condition = context.conditions().getOrDefault(field, Condition.UNRESOLVED);
                if (condition == Condition.UNRESOLVED) throw new CodecException("CONDITION_UNRESOLVED", field, 0);
                if (condition == Condition.APPLIES) {
                    required(message, field);
                    if (rule.equals("CE")) echo(message, context, field);
                } else if (present) throw new CodecException("CONDITION_NOT_APPLICABLE", field, 0);
            }
            default -> throw new CodecException("PRESENCE_RULE_UNRESOLVED", field, 0);
        }
    }
    private static IsoMessage forwarding(ValidationContext context, int field) {
        if (context.forwardedFrom() == null) throw new CodecException("FORWARD_SOURCE_REQUIRED", field, 0);
        return context.forwardedFrom();
    }
    private static void required(IsoMessage message, int field) {
        var value = message.fields().get(field);
        if (value == null || value instanceof IsoMessage.Text text && text.value().isEmpty()
                || value instanceof IsoMessage.Binary binary && binary.value().length == 0)
            throw new CodecException("PROFILE_REQUIRED", field, 0);
    }
    private static void echo(IsoMessage message, ValidationContext context, int field) {
        if (!context.echoValues().containsKey(field)) throw new CodecException("ECHO_SOURCE_REQUIRED", field, 0);
        if (!message.fields().get(field).equals(context.echoValues().get(field))) throw new CodecException("PROFILE_ECHO", field, 0);
    }
}
