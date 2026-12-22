package vn.acq.simulator.common.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.util.Map;

/** Chỉ chuyển DTO lưu trữ có cấu trúc; không dùng map DB làm response trực tiếp. */
public final class StoredJson {
    private static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private StoredJson() {}
    public static Map<String,Object> object(Object value) {
        return JSON.convertValue(value,JSON.getTypeFactory().constructMapType(java.util.LinkedHashMap.class,String.class,Object.class));
    }
    public static <T> T read(Map<String,Object> value,Class<T> type) { return JSON.convertValue(value,type); }
}
