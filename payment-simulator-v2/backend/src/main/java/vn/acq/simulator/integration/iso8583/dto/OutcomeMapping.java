package vn.acq.simulator.integration.iso8583.dto;

import vn.acq.simulator.transaction.port.ValidatedResponse.Outcome;

public record OutcomeMapping(String code,String description,String sourceAction,String source,Outcome outcome) {}
