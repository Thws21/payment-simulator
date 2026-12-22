package vn.acq.simulator.review.dto;
import vn.acq.simulator.common.api.InputRules;
public record ReviewRequest(String action,String note) {
    public ReviewRequest {InputRules.matches(action,"NOTE_ADDED|MARKED_REVIEWED");note=InputRules.requiredText(note,2000);}
}
