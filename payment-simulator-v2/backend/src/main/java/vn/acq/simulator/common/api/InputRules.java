package vn.acq.simulator.common.api;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public final class InputRules {
    private InputRules() {}
    public static String requiredText(String value,int maxLength) {
        if(value==null || value.trim().isEmpty() || value.trim().length()>maxLength) throw new ApiException("INVALID_REQUEST");
        return value.trim();
    }
    public static void matches(String value,String regex) {
        if(value==null || !value.matches(regex)) throw new ApiException("INVALID_REQUEST");
    }
    public static Pageable page(int page,int size,String sort) {
        if(page<0 || size<1 || size>100) throw new ApiException("INVALID_REQUEST");
        return PageRequest.of(page,size,Sort.by(Sort.Order.desc(sort),Sort.Order.desc("id")));
    }
    public static String contains(String keyword) {
        String value=keyword==null?"":keyword.trim().toLowerCase(java.util.Locale.ROOT);
        if(value.length()>200) throw new ApiException("INVALID_REQUEST");
        return "%"+value.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
    }
}
