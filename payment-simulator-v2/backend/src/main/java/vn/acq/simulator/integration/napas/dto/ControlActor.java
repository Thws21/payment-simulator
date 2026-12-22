package vn.acq.simulator.integration.napas.dto;

import java.util.UUID;

public record ControlActor(UUID userId,Source source) {
    public enum Source { WEB,SERVER_SCRIPT,STARTUP }
    public ControlActor { if(source==null || (source==Source.WEB)!=(userId!=null)) throw new IllegalArgumentException("Invalid control actor"); }
    public static ControlActor serverScript() { return new ControlActor(null,Source.SERVER_SCRIPT); }
    public static ControlActor startup() { return new ControlActor(null,Source.STARTUP); }
}
