package ntic.tlsi.gestiondoctorat2.entities;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * One Candidate's registration for one competition.
 * Exam scores/copies still live on Candidat until the later migration.
 */
@Entity
@Table(name = "competition_enrollment",
       uniqueConstraints = {
           @UniqueConstraint(name = "uk_enrollment_competition_candidate",
                   columnNames = {"competition_id", "candidate_id"}),
           @UniqueConstraint(name = "uk_enrollment_competition_code",
                   columnNames = {"competition_id", "anonymous_code"})
       })
public class CompetitionEnrollment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "competition_id", nullable = false)
    private InfoConcour competition;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_id", nullable = false)
    private Candidat candidate;

    @Column(nullable = false, updatable = false)
    private Instant registeredAt;

    // Unique only within one competition. Null means not yet anonymized.
    @Column(name = "anonymous_code", length = 7)
    private String anonymousCode;

    public enum Eligibility { PENDING, ELIGIBLE, INELIGIBLE }
    public enum Attendance { NOT_RECORDED, PRESENT, ABSENT }

    // Nullable for existing enrollments: unknown is not an implicit approval.
    @Enumerated(EnumType.STRING)
    private Eligibility eligibility;

    @Enumerated(EnumType.STRING)
    private Attendance attendance;

    public Eligibility getEligibility() {
        return eligibility == null ? Eligibility.PENDING : eligibility;
    }

    public Attendance getAttendance() {
        return attendance == null ? Attendance.NOT_RECORDED : attendance;
    }

    public void reviewEligibility(Eligibility decision) {
        if (decision == null || decision == Eligibility.PENDING) {
            throw new IllegalArgumentException("An eligibility decision is required");
        }
        if (getAttendance() != Attendance.NOT_RECORDED && getEligibility() != decision) {
            throw new IllegalStateException("Eligibility cannot change after attendance is recorded");
        }
        eligibility = decision;
    }

    public void recordAttendance(Attendance decision) {
        if (decision == null || decision == Attendance.NOT_RECORDED || getEligibility() != Eligibility.ELIGIBLE) {
            throw new IllegalArgumentException("Attendance requires an eligible candidate and a decision");
        }
        attendance = decision;
    }

    protected CompetitionEnrollment() {}

    public CompetitionEnrollment(InfoConcour competition, Candidat candidate) {
        this.competition = competition;
        this.candidate = candidate;
        this.registeredAt = Instant.now();
        this.eligibility = Eligibility.PENDING;
        this.attendance = Attendance.NOT_RECORDED;
    }

    public Long getId() { return id; }
    public InfoConcour getCompetition() { return competition; }
    public Candidat getCandidate() { return candidate; }
    public Instant getRegisteredAt() { return registeredAt; }
    public String getAnonymousCode() { return anonymousCode; }
    public void assignAnonymousCode(String code) {
        if (code == null || !code.matches("[0-9]{7}")) {
            throw new IllegalArgumentException("Anonymization code must contain seven digits");
        }
        if (anonymousCode != null && !anonymousCode.equals(code)) {
            throw new IllegalStateException("An already assigned anonymization code cannot change");
        }
        this.anonymousCode = code;
    }
}
