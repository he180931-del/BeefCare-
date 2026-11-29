package vn.edu.fpt.beefcare.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.io.Serializable;
import java.time.Instant;

/**
 * Deployment demo-seed ledger.  A row belongs to one explicit scenario key and
 * version, so reruns can be made idempotent without guessing ownership from a
 * cattle code or deleting unrelated farm data.
 */
@Entity
@Table(name = "scenario_seed_run", uniqueConstraints = @UniqueConstraint(name = "uq_scenario_seed_key_version", columnNames = { "scenario_key", "version_no" }))
public class ScenarioSeedRun implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    private Long id;

    @Column(name = "scenario_key", nullable = false, length = 80)
    private String scenarioKey;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(name = "as_of", nullable = false)
    private Instant asOf;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "farm_ids", length = 2000)
    private String farmIds;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "message", length = 2000)
    private String message;

    public Long getId() { return id; }
    public String getScenarioKey() { return scenarioKey; }
    public void setScenarioKey(String scenarioKey) { this.scenarioKey = scenarioKey; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public Instant getAsOf() { return asOf; }
    public void setAsOf(Instant asOf) { this.asOf = asOf; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getFarmIds() { return farmIds; }
    public void setFarmIds(String farmIds) { this.farmIds = farmIds; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
