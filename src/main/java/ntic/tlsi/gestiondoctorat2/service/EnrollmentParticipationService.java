package ntic.tlsi.gestiondoctorat2.service;

import ntic.tlsi.gestiondoctorat2.entities.*;
import ntic.tlsi.gestiondoctorat2.repo.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

@Service
public class EnrollmentParticipationService {
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    private final InfoConRepo competitions;
    private final CompetitionEnrollmentRepo enrollments;
    private final EnrollmentExamPaperRepo papers;

    public EnrollmentParticipationService(InfoConRepo competitions, CompetitionEnrollmentRepo enrollments,
                                          EnrollmentExamPaperRepo papers) {
        this.competitions = competitions;
        this.enrollments = enrollments;
        this.papers = papers;
    }

    @Transactional
    public void review(Long competitionId, Long enrollmentId, String username, CompetitionEnrollment.Eligibility decision) {
        CompetitionEnrollment enrollment = editableEnrollment(competitionId, enrollmentId, username);
        if (decision == null || decision == CompetitionEnrollment.Eligibility.PENDING) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An eligibility decision is required");
        }
        if (enrollment.getAttendance() != CompetitionEnrollment.Attendance.NOT_RECORDED
                && enrollment.getEligibility() != decision) {
            throw conflict("Eligibility cannot change after attendance is recorded");
        }
        enrollment.reviewEligibility(decision);
    }

    @Transactional
    public void attend(Long competitionId, Long enrollmentId, String username, CompetitionEnrollment.Attendance decision) {
        CompetitionEnrollment enrollment = editableEnrollment(competitionId, enrollmentId, username);
        if (decision == null || decision == CompetitionEnrollment.Attendance.NOT_RECORDED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An attendance decision is required");
        }
        if (enrollment.getEligibility() != CompetitionEnrollment.Eligibility.ELIGIBLE) {
            throw conflict("Only eligible candidates can have attendance recorded");
        }
        if (!attendanceAvailable(enrollment.getCompetition())) {
            throw conflict("Attendance cannot be recorded before the exam day");
        }
        enrollment.recordAttendance(decision);
    }

    @Transactional(readOnly = true)
    public Optional<ParticipationStatus> candidateStatus(Long competitionId, String username) {
        return enrollments.findByCompetition_IdAndCandidate_Username(competitionId, username)
                .map(e -> new ParticipationStatus(e.getEligibility(), e.getAttendance()));
    }

    public boolean attendanceAvailable(InfoConcour competition) {
        var date = competition.getDateConcour();
        if (date == null) return false;
        LocalDate day = date instanceof java.sql.Date sql ? sql.toLocalDate()
                : date.toInstant().atZone(ZONE).toLocalDate();
        return !LocalDate.now(ZONE).isBefore(day);
    }

    public boolean decisionsOpen(InfoConcour competition) {
        return competition.effectivePhase() == CompetitionPhase.REGISTRATION
                && competition.registrationClosedForPreparation(LocalDateTime.now(ZONE))
                && !enrollments.existsByCompetition_IdAndAnonymousCodeIsNotNull(competition.getId())
                && !papers.existsByEnrollment_Competition_Id(competition.getId());
    }

    private CompetitionEnrollment editableEnrollment(Long competitionId, Long enrollmentId, String username) {
        InfoConcour competition = competitions.findLockedById(competitionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Competition not found"));
        if (username == null || competition.getVd() == null || !username.equals(competition.getVd().getUsername())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the competition owner may manage participation");
        }
        CompetitionEnrollment enrollment = enrollments.findById(enrollmentId)
                .filter(e -> e.getCompetition().getId().equals(competitionId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found in competition"));
        if (!decisionsOpen(competition)) {
            throw conflict("Participation decisions require closed registration and no exam preparation");
        }
        return enrollment;
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    public record ParticipationStatus(CompetitionEnrollment.Eligibility eligibility,
                                      CompetitionEnrollment.Attendance attendance) {}
}
