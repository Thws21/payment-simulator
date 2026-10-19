package vn.acq.simulator.common;

import java.util.Set;
import vn.acq.simulator.common.exception.ApiException;

public final class EnvironmentValidator {
    private EnvironmentValidator(){}
    public static void requireValid(String value){
        if(!Set.of("MOCK","WAY4").contains(value))
            throw new ApiException(400,"INVALID_ENVIRONMENT","Môi trường không hợp lệ");
    }
}
