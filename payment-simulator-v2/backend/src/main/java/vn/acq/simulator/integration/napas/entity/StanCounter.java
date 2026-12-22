package vn.acq.simulator.integration.napas.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.time.LocalDate;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "stan_counters")
@JsonIgnoreType
public class StanCounter {
    @Id
    @Column(name = "utc_day", nullable = false)
    private LocalDate utcDay;

    @Column(name = "last_value", nullable = false)
    private Integer lastValue;

    public StanCounter() {}

    public LocalDate getUtcDay() { return utcDay; }
    public void setUtcDay(LocalDate utcDay) { this.utcDay = utcDay; }

    public Integer getLastValue() { return lastValue; }
    public void setLastValue(Integer lastValue) { this.lastValue = lastValue; }
}
