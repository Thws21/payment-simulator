package vn.acq.simulator.auth.service;

import vn.acq.simulator.common.api.ApiException;

public final class PasswordPolicy {
    private PasswordPolicy() {}
    public static void validate(String value) {
        if(value==null || !value.matches("[!-~]{8,128}")) throw new ApiException("INVALID_REQUEST");
    }
}
