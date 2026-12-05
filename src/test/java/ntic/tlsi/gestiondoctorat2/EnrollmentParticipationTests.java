package ntic.tlsi.gestiondoctorat2;

import ntic.tlsi.gestiondoctorat2.entities.*;
import ntic.tlsi.gestiondoctorat2.repo.*;
import ntic.tlsi.gestiondoctorat2.service.EnrollmentParticipationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.Date;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EnrollmentParticipationTests {
    @Autowired EnrollmentParticipationService participation;
    @Autowired InfoConRepo competitions;
    @Autowired CompetitionEnrollmentRepo enrollments;
    @Autowired VDRepo owners;
    @Autowired CandidatRepo candidates;
    @Autowired MockMvc mvc;

    @Test
    void reviewAndAttendanceAreExplicitAndRetrySafe() {
        var e = enrollment("owner", "candidate");
        assertEquals(CompetitionEnrollment.Eligibility.PENDING, e.getEligibility());
        assertEquals(CompetitionEnrollment.Attendance.NOT_RECORDED, e.getAttendance());
        var id = e.getCompetition().getId();
        participation.review(id, e.getId(), "owner", CompetitionEnrollment.Eligibility.ELIGIBLE);
        participation.attend(id, e.getId(), "owner", CompetitionEnrollment.Attendance.PRESENT);
        participation.attend(id, e.getId(), "owner", CompetitionEnrollment.Attendance.PRESENT);
        assertEquals(CompetitionEnrollment.Attendance.PRESENT,
                participation.candidateStatus(id, e.getCandidate().getUsername()).orElseThrow().attendance());
        assertTrue(participation.candidateStatus(id, "unrelated").isEmpty());
        assertThrows(ResponseStatusException.class, () -> participation.review(id, e.getId(), "owner",
                CompetitionEnrollment.Eligibility.INELIGIBLE));
    }

    @Test
    void rejectedCandidateCannotHaveAttendanceRecorded() {
        var e = enrollment("owner", "candidate");
        var id = e.getCompetition().getId();
        participation.review(id, e.getId(), "owner", CompetitionEnrollment.Eligibility.INELIGIBLE);
        assertThrows(ResponseStatusException.class, () -> participation.attend(id, e.getId(), "owner",
                CompetitionEnrollment.Attendance.PRESENT));
        assertEquals(CompetitionEnrollment.Attendance.NOT_RECORDED, e.getAttendance());
    }

    @Test
    void preparationLocksDecisions() {
        var e = enrollment("owner", "candidate");
        e.assignAnonymousCode("0001234");
        enrollments.flush();
        assertThrows(ResponseStatusException.class, () -> participation.review(e.getCompetition().getId(),
                e.getId(), "owner", CompetitionEnrollment.Eligibility.ELIGIBLE));
    }

    @Test
    @WithMockUser(username = "foreign-owner", roles = "VD")
    void foreignOwnerCannotPostDecision() throws Exception {
        var e = enrollment("owner", "candidate");
        mvc.perform(post("/vd/reviewEligibility").with(csrf())
                .param("competitionId", e.getCompetition().getId().toString())
                .param("enrollmentId", e.getId().toString()).param("decision", "ELIGIBLE"))
                .andExpect(status().isForbidden());
        assertEquals(CompetitionEnrollment.Eligibility.PENDING, e.getEligibility());
    }

    @Test
    @WithMockUser(username = "owner", roles = "VD")
    void ownerCanRecordDecisionsThroughForms() throws Exception {
        var e = enrollment("owner", "candidate");
        String competition = e.getCompetition().getId().toString();
        String id = e.getId().toString();
        mvc.perform(post("/vd/reviewEligibility").param("competitionId", competition)
                .param("enrollmentId", id).param("decision", "ELIGIBLE")).andExpect(status().isForbidden());
        mvc.perform(post("/vd/reviewEligibility").with(csrf()).param("competitionId", competition)
                .param("enrollmentId", id).param("decision", "ELIGIBLE")).andExpect(status().is3xxRedirection());
        mvc.perform(post("/vd/recordAttendance").with(csrf()).param("competitionId", competition)
                .param("enrollmentId", id).param("decision", "PRESENT")).andExpect(status().is3xxRedirection());
        assertEquals(CompetitionEnrollment.Attendance.PRESENT, e.getAttendance());
    }

    private CompetitionEnrollment enrollment(String ownerName, String prefix) {
        VD owner = owners.findByUsername(ownerName).map(VD.class::cast).orElseGet(() ->
                owners.saveAndFlush(new VD(ownerName, "test-password-12345", ownerName + "@example.test",
                        "Vice", "Dean", Role.VD, new Date())));
        InfoConcour comp = new InfoConcour(2, "Participation", Matier.ALGO, Matier.EDL, new Date());
        comp.setVd(owner);
        var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Paris"));
        comp.setRegistrationOpensAt(now.minusDays(2));
        comp.setRegistrationClosesAt(now.minusDays(1));
        competitions.saveAndFlush(comp);
        String username = prefix + UUID.randomUUID();
        Candidat c = candidates.saveAndFlush(new Candidat(username, "test-password-12345",
                username + "@example.test", "Test", "Candidate", Role.CANDIDAT, new Date(), null, 0));
        return enrollments.saveAndFlush(new CompetitionEnrollment(comp, c));
    }
}
