package vn.acq.simulator.common.api;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Component
public class ResponseCatalog {
    public record Translation(String vi, String en) {
        String resolve(Locale locale) { return locale != null && "en".equals(locale.getLanguage()) ? en : vi; }
    }
    public record Entry(int status, String vi, String en, Map<String, Translation> reasons) {}
    private final Map<String, Entry> entries;
    private final Translation invalidField;

    public ResponseCatalog() { this(new ClassPathResource("api-responses.yml")); }

    public ResponseCatalog(Resource resource) {
        try {
            var loader = new YamlPropertiesFactoryBean(); loader.setResources(resource);
            Properties loaded = loader.getObject();
            if (loaded == null) throw new IllegalArgumentException();
            // YAML giữ status dưới dạng Integer; Properties.stringPropertyNames bỏ qua giá trị này.
            var properties = new Properties();
            loaded.forEach((key,value) -> properties.setProperty(key.toString(),value.toString()));
            var result = new LinkedHashMap<String, Entry>();
            for (String key : properties.stringPropertyNames().stream().sorted().toList()) {
                if (!key.startsWith("responses.") || !key.endsWith(".status")) continue;
                String code=key.substring(10,key.length()-7);
                if (!code.matches("[A-Z][A-Z0-9_]+")) throw new IllegalArgumentException();
                String prefix="responses."+code;
                int status=Integer.parseInt(required(properties,key));
                if (status<200 || status>599) throw new IllegalArgumentException();
                Translation message=translation(properties,prefix+".message");
                var reasons=new LinkedHashMap<String,Translation>();
                String reasonPrefix=prefix+".reasons.";
                for(String reasonKey:properties.stringPropertyNames()) {
                    if(reasonKey.startsWith(reasonPrefix)) {
                        String reason=reasonKey.substring(reasonPrefix.length()).split("\\.")[0];
                        if (!reason.matches("[A-Z][A-Z0-9_]+")) throw new IllegalArgumentException();
                        reasons.put(reason,translation(properties,reasonPrefix+reason));
                    }
                }
                result.put(code,new Entry(status,message.vi(),message.en(),Map.copyOf(reasons)));
            }
            if(result.isEmpty()) throw new IllegalArgumentException();
            invalidField=translation(properties,"fields.invalid");
            entries=Map.copyOf(result);
        } catch(RuntimeException exception) {
            throw new IllegalStateException("Invalid API response catalog",exception);
        }
    }
    private static Translation translation(Properties source,String prefix) {
        return new Translation(required(source,prefix+".vi"),required(source,prefix+".en"));
    }
    private static String required(Properties source,String key) {
        String value=source.getProperty(key);
        if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing catalog translation");
        return value;
    }
    public Map<String,Entry> entries() { return entries; }
    public Entry entry(String code) {
        Entry entry=entries.get(code);
        if(entry==null) throw new IllegalArgumentException("Unknown API response code");
        return entry;
    }
    public String message(String code,String reason,Locale locale) {
        Entry entry=entry(code);
        if(reason==null) return new Translation(entry.vi(),entry.en()).resolve(locale);
        Translation message=entry.reasons().get(reason);
        if(message==null) throw new IllegalArgumentException("Unknown API response reason");
        return message.resolve(locale);
    }
    public String invalidFieldMessage(Locale locale) { return invalidField.resolve(locale); }
}
