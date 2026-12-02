package ntic.tlsi.gestiondoctorat2;

import ntic.tlsi.gestiondoctorat2.entities.*;
import ntic.tlsi.gestiondoctorat2.repo.*;
import ntic.tlsi.gestiondoctorat2.service.EnrollmentAnonymizationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EnrollmentAnonymizationTests {
    @Autowired private EnrollmentAnonymizationService codes;
    @Autowired private CompetitionEnrollmentRepo enrollments;
    @Autowired private InfoConRepo competitions;
    @Autowired private CandidatRepo candidates;
    @Autowired private EnrollmentExamPaperRepo papers;
    @Autowired private MockMvc mvc;
    @Autowired private VDRepo viceDeans;

    @Autowired private ntic.tlsi.gestiondoctorat2.service.CompetitionEnrollmentService registration;
    @Autowired private ntic.tlsi.gestiondoctorat2.service.EnrollmentExamPreparationService preparation;

    @Test
    void closingBoundaryIsInclusiveForPreparation() {
        var close = java.time.LocalDateTime.of(2030, 1, 1, 12, 0);
        InfoConcour comp = new InfoConcour();
        comp.setRegistrationOpensAt(close.minusDays(1));
        comp.setRegistrationClosesAt(close);
        assertFalse(comp.registrationClosedForPreparation(close.minusDays(2)));
        assertFalse(comp.registrationClosedForPreparation(close.minusNanos(1)));
        assertTrue(comp.registrationClosedForPreparation(close));
        assertTrue(comp.registrationClosedForPreparation(close.plusNanos(1)));
    }

    @Test
    void prematureAllocationDoesNotFreezeOpenRegistration() {
        var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Paris"));
        InfoConcour comp = new InfoConcour(2, "Open registration", Matier.ALGO, Matier.EDL,
                Date.from(Instant.now().plusSeconds(3 * 86400)));
        comp.setRegistrationOpensAt(now.minusHours(1));
        comp.setRegistrationClosesAt(now.plusHours(1));
        comp.setVd(owner("vice-dean"));
        competitions.saveAndFlush(comp);
        Candidat first = candidate();
        Candidat second = candidate();
        registration.register(comp.getId(), first.getUsername());
        assertEquals(org.springframework.http.HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> codes.assignCodes(comp.getId(), "vice-dean")).getStatusCode());
        assertEquals(CompetitionPhase.REGISTRATION, comp.effectivePhase());
        assertNull(enrollments.findByCompetition_IdAndCandidate_Username(comp.getId(), first.getUsername())
                .orElseThrow().getAnonymousCode());
        registration.register(comp.getId(), second.getUsername());
        assertTrue(registration.isRegistered(comp.getId(), second.getUsername()));
    }

    @Test
    void preparationRejectsOpenWindowEvenWithPreviouslyAssignedCodes() {
        var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Paris"));
        InfoConcour comp = new InfoConcour(2, "Open registration", Matier.ALGO, Matier.EDL,
                Date.from(Instant.now().plusSeconds(3 * 86400)));
        comp.setRegistrationOpensAt(now.minusHours(1));
        comp.setRegistrationClosesAt(now.plusHours(1));
        comp.setVd(owner("vice-dean"));
        competitions.saveAndFlush(comp);
        CompetitionEnrollment enrolled = new CompetitionEnrollment(comp, candidate());
        enrolled.assignAnonymousCode("0000123");
        enrollments.saveAndFlush(enrolled);
        assertEquals(org.springframework.http.HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> preparation.initializePapers(comp.getId())).getStatusCode());
        assertEquals(org.springframework.http.HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> preparation.initializeCorrections(comp.getId())).getStatusCode());
        assertTrue(papers.findByEnrollment_Id(enrolled.getId()).isEmpty());
    }

    @Test
    void closedWindowAllowsCodeAllocationAndRetry() {
        var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Paris"));
        InfoConcour comp = new InfoConcour(2, "Closed registration", Matier.ALGO, Matier.EDL, new Date());
        comp.setRegistrationOpensAt(now.minusDays(2));
        comp.setRegistrationClosesAt(now.minusDays(1));
        comp.setVd(owner("vice-dean"));
        competitions.saveAndFlush(comp);
        CompetitionEnrollment enrolled = enrollments.saveAndFlush(new CompetitionEnrollment(comp, candidate()));
        assertEquals(1, codes.assignCodes(comp.getId(), "vice-dean"));
        String code = enrolled.getAnonymousCode();
        assertNotNull(code);
        assertEquals(0, codes.assignCodes(comp.getId(), "vice-dean"));
        assertEquals(code, enrolled.getAnonymousCode());
        assertEquals(2, preparation.initializePapers(comp.getId()));
    }

    @Test
    void repeatedAllocationPreservesCodesAndDoesNotUpdateLegacyCandidateCode() {
        InfoConcour competition = competition(false);
        Candidat first = candidate();
        Candidat second = candidate();
        CompetitionEnrollment a = enrollments.saveAndFlush(new CompetitionEnrollment(competition, first));
        CompetitionEnrollment b = enrollments.saveAndFlush(new CompetitionEnrollment(competition, second));

        assertEquals(2, codes.assignCodes(competition.getId(), "vice-dean"));
        assertEquals(CompetitionPhase.PREPARATION, competition.effectivePhase());
        String firstCode = a.getAnonymousCode();
        String secondCode = b.getAnonymousCode();
        assertNotNull(firstCode);
        assertEquals(7, firstCode.length());
        assertTrue(firstCode.matches("[0-9]{7}"));
        assertNotEquals(firstCode, secondCode);
        assertEquals(0, codes.assignCodes(competition.getId(), "vice-dean"));
        assertEquals(firstCode, a.getAnonymousCode());
        assertEquals(secondCode, b.getAnonymousCode());
        assertNull(first.getCode());
        assertNull(second.getCode());
    }

    @Test
    void codesHaveIndependentNamespacesAcrossCompetitions() {
        Candidat candidate = candidate();
        InfoConcour first = competition(false);
        CompetitionEnrollment old = enrollments.saveAndFlush(new CompetitionEnrollment(first, candidate));
        old.assignAnonymousCode("0123456");
        enrollments.flush();

        InfoConcour second = competition(false);
        CompetitionEnrollment current = enrollments.saveAndFlush(new CompetitionEnrollment(second, candidate));
        // Same code in a different competition is valid.
        current.assignAnonymousCode("0123456");
        enrollments.flush();

        assertEquals("0123456", old.getAnonymousCode());
        assertEquals("0123456", current.getAnonymousCode());
        assertEquals(0, codes.assignCodes(second.getId(), "vice-dean"));
    }

    @Test
    void rejectsPublishedButAllowsPreviousUnpublishedCompetitions() {
        InfoConcour published = competition(true);
        enrollments.saveAndFlush(new CompetitionEnrollment(published, candidate()));
        assertEquals(org.springframework.http.HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class,
                    () -> codes.assignCodes(published.getId(), "vice-dean")).getStatusCode());

        InfoConcour previous = competition(false);
        enrollments.saveAndFlush(new CompetitionEnrollment(previous, candidate()));
        competition(false);
        assertEquals(1, codes.assignCodes(previous.getId(), "vice-dean"));
    }

    @Test
    void preparationBlocksLateCodeAssignmentButPreservesIdempotentRetry() {
        InfoConcour comp = competition(false);
        CompetitionEnrollment coded = enrollments.saveAndFlush(
                new CompetitionEnrollment(comp, candidate()));
        coded.assignAnonymousCode("0000020");
        enrollments.flush();
        papers.saveAndFlush(new EnrollmentExamPaper(coded, Matier.ALGO));

        // Already assigned codes remain stable on retry.
        assertEquals(0, codes.assignCodes(comp.getId(), "vice-dean"));
        assertEquals("0000020", coded.getAnonymousCode());

        CompetitionEnrollment pending = enrollments.saveAndFlush(
                new CompetitionEnrollment(comp, candidate()));
        assertEquals(org.springframework.http.HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class,
                        () -> codes.assignCodes(comp.getId(), "vice-dean")).getStatusCode());
        assertNull(pending.getAnonymousCode());
    }

    @Test
    void rejectsNoRegistrationsAndInvalidCompetition() {
        InfoConcour comp = competition(false);
        assertEquals(org.springframework.http.HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class,
                    () -> codes.assignCodes(comp.getId(), "vice-dean")).getStatusCode());
        assertEquals(org.springframework.http.HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class,
                    () -> codes.assignCodes(Long.MAX_VALUE, "vice-dean")).getStatusCode());
    }

    @Test
    void entityDoesNotAllowChangingExistingCode() {
        InfoConcour comp = competition(false);
        CompetitionEnrollment enrollment = enrollments.saveAndFlush(new CompetitionEnrollment(comp, candidate()));
        assertThrows(IllegalArgumentException.class, () -> enrollment.assignAnonymousCode("x123"));
        enrollment.assignAnonymousCode("0000001");
        enrollment.assignAnonymousCode("0000001");
        assertThrows(IllegalStateException.class, () -> enrollment.assignAnonymousCode("0000002"));
        assertEquals("0000001", enrollment.getAnonymousCode());
    }

    @Test
    @WithMockUser(username = "vice-dean", roles = "VD")
    void vdCanInspectCodesAndPostIsCsrfProtected() throws Exception {
        InfoConcour comp = competition(false);
        enrollments.saveAndFlush(new CompetitionEnrollment(comp, candidate()));
        mvc.perform(get("/vd/enrollmentCodes"))
                .andExpect(status().isOk())
                .andExpect(view().name("VDEnrollmentCodes"))
                .andExpect(model().attributeExists("enrollmentCodes"));
        mvc.perform(get("/vd/assignEnrollmentCodes")).andExpect(status().isMethodNotAllowed());
        mvc.perform(post("/vd/assignEnrollmentCodes").param("competitionId", comp.getId().toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/vd/assignEnrollmentCodes").with(csrf())
                .param("competitionId", comp.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vd/enrollmentCodes?competitionId=" + comp.getId()));
    }

    @Test
    @WithMockUser(username = "vice-dean", roles = "VD")
    void legacyCodeEndpointCannotAssignUnregisteredCandidate() throws Exception {
        Candidat unregistered = candidate();
        long before = enrollments.count();
        mvc.perform(post("/vd/generateCodes").with(csrf())
                        .param("selectedCandidates", unregistered.getId().toString()))
                .andExpect(status().isGone());
        assertNull(candidates.findCandidatOptionalById(unregistered.getId()).orElseThrow().getCode());
        assertEquals(before, enrollments.count());
    }

    @Test
    @WithMockUser(username = "vice-dean", roles = "VD")
    void legacyCodePageRedirectsToCompetitionScopedAnonymization() throws Exception {
        mvc.perform(get("/vd/getCandidatsCode"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/vd/enrollmentCodes"));
    }

    @Test
    @WithMockUser(username = "vice-dean", roles = "VD")
    void legacyCodeWriteRequiresCsrf() throws Exception {
        mvc.perform(post("/vd/generateCodes").param("selectedCandidates", "1"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "regular-candidate", roles = "CANDIDAT")
    void candidateCannotAccessRetiredLegacyCodePage() throws Exception {
        mvc.perform(get("/vd/getCandidatsCode")).andExpect(status().isForbidden());
        mvc.perform(post("/vd/generateCodes").with(csrf())
                        .param("selectedCandidates", "1")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "regular-candidate", roles = "CANDIDAT")
    void candidateCannotReadOrAllocateRegistrationCodes() throws Exception {
        InfoConcour comp = competition(false);
        mvc.perform(get("/vd/enrollmentCodes")).andExpect(status().isForbidden());
        mvc.perform(post("/vd/assignEnrollmentCodes").with(csrf())
                .param("competitionId", comp.getId().toString())).andExpect(status().isForbidden());
    }

    private InfoConcour competition(boolean published) {
        InfoConcour competition = new InfoConcour(2, "Anonymization", Matier.ALGO, Matier.EDL, new Date());
        competition.setVd(owner("vice-dean"));
        if (published) competition.setResultsPublishedAt(Instant.now());
        return competitions.saveAndFlush(competition);
    }

    @Test
    @WithMockUser(username = "vice-dean", roles = "VD")
    void foreignCompetitionIsExcludedAndDirectAccessIsForbidden() throws Exception {
        InfoConcour own = competition(false);
        CompetitionEnrollment ownEnrollment = enrollments.saveAndFlush(new CompetitionEnrollment(own, candidate()));
        InfoConcour foreign = new InfoConcour(2, "Foreign competition", Matier.ALGO, Matier.EDL, new Date());
        foreign.setVd(owner("other-vice-dean"));
        competitions.saveAndFlush(foreign);
        Candidat foreignCandidate = candidate();
        CompetitionEnrollment foreignEnrollment = enrollments.saveAndFlush(new CompetitionEnrollment(foreign, foreignCandidate));

        String html = mvc.perform(get("/vd/enrollmentCodes"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(html.contains(ownEnrollment.getCandidate().getUsername()));
        assertFalse(html.contains(foreignCandidate.getUsername()));
        assertFalse(html.contains("Foreign competition"));
        mvc.perform(get("/vd/enrollmentCodes").param("competitionId", foreign.getId().toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/vd/assignEnrollmentCodes").with(csrf())
                .param("competitionId", foreign.getId().toString()))
                .andExpect(status().isForbidden());
        assertNull(foreignEnrollment.getAnonymousCode());
        assertEquals(CompetitionPhase.REGISTRATION, foreign.effectivePhase());
    }

    @Test
    void serviceRejectsForeignAndUnownedCompetitions() {
        InfoConcour own = competition(false);
        enrollments.saveAndFlush(new CompetitionEnrollment(own, candidate()));
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> codes.listCodes(own.getId(), "other-vice-dean")).getStatusCode());
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> codes.assignCodes(own.getId(), "other-vice-dean")).getStatusCode());
        InfoConcour unowned = competitions.saveAndFlush(new InfoConcour(2, "Unowned", Matier.ALGO, Matier.EDL, new Date()));
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> codes.listCodes(unowned.getId(), "vice-dean")).getStatusCode());
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> codes.assignCodes(unowned.getId(), "vice-dean")).getStatusCode());
    }

    private VD owner(String username) {
        return viceDeans.findByUsername(username).map(VD.class::cast).orElseGet(() ->
                viceDeans.saveAndFlush(new VD(username, "test-password-12345", username + "@example.test",
                        "Vice", "Dean", Role.VD, new Date())));
    }

    private Candidat candidate() {
        String token = UUID.randomUUID().toString();
        return candidates.saveAndFlush(new Candidat(
                "candidate-" + token, "test-password-12345", token + "@example.test",
                "Sample", "Candidate", Role.CANDIDAT, new Date(), null, 0));
    }
}
