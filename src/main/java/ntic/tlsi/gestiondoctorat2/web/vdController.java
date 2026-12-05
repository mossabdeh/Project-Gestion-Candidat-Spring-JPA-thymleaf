package ntic.tlsi.gestiondoctorat2.web;


import jakarta.validation.Valid;

import ntic.tlsi.gestiondoctorat2.entities.*;

import ntic.tlsi.gestiondoctorat2.repo.CandidatRepo;
import ntic.tlsi.gestiondoctorat2.repo.InfoConRepo;
import ntic.tlsi.gestiondoctorat2.repo.VDRepo;
import ntic.tlsi.gestiondoctorat2.service.serviceUser;
import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;

@Controller
@RequestMapping("/vd")
public class vdController extends BaseController{
    private final serviceUser serviceUser;
    @Autowired
    private InfoConRepo conRepo ;
    @Autowired
    private VDRepo vdRepo;
    @Autowired
    private StaffProfileService staffProfiles;
    @Autowired
    private ntic.tlsi.gestiondoctorat2.service.CompetitionSetupService competitionSetup;
    @Autowired
    private CandidatRepo candidatRepo;
    @Autowired
    private ntic.tlsi.gestiondoctorat2.service.CompetitionPreparationService preparationService;
    @Autowired
    private ntic.tlsi.gestiondoctorat2.service.EnrollmentAnonymizationService anonymizationService;

    @Autowired
    private ntic.tlsi.gestiondoctorat2.service.EnrollmentParticipationService participation;

    @Autowired
    public vdController(ntic.tlsi.gestiondoctorat2.service.serviceUser serviceUser) {
        this.serviceUser = serviceUser;
    }


    @GetMapping("/InfoConcourAdd")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String VDInfoConcourAdd(Model model) {
        model.addAttribute("infoConcour", new CompetitionCreateForm());
        return "InfoConcourAdd";
    }

    @PostMapping("/saveInfoConcour")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String saveInfoConcour(
            @Valid @ModelAttribute("infoConcour") CompetitionCreateForm form,
            BindingResult bindingResult, Authentication authentication) {
        if (bindingResult.hasErrors()) return "InfoConcourAdd";

        VD viceDean = vdRepo.findByUsername(authentication.getName())
                .filter(VD.class::isInstance)
                .map(VD.class::cast)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Vice Dean account not found"));
        InfoConcour competition = form.toCompetition();
        competition.setVd(viceDean);
        conRepo.save(competition);
        return "redirect:/vdPage";
    }

    @GetMapping("/editCompetition")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String editCompetition(@RequestParam("id") Long id, Model model,
                                  Authentication authentication) {
        model.addAttribute("infoConcour", competitionSetup.editForm(id, authentication.getName()));
        return "InfoConcourEdit";
    }

    @PostMapping("/saveEditedCompetition")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String saveEditedCompetition(
            @Valid @ModelAttribute("infoConcour") CompetitionEditForm form,
            BindingResult bindingResult, Authentication authentication) {
        // Even invalid submissions must not disclose or permit foreign/locked competitions.
        competitionSetup.editForm(form.getId(), authentication.getName());
        if (bindingResult.hasErrors()) return "InfoConcourEdit";
        competitionSetup.update(form, authentication.getName());
        return "redirect:/vd/enrollmentCodes?competitionId=" + form.getId();
    }

    /** The legacy Candidate-wide identity/code table is retired. */
    @GetMapping("/getCandidatsCode")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String getCandidatsCode() {
        return "redirect:/vd/enrollmentCodes";
    }

    /**
     * Never issue codes to arbitrary Candidate IDs outside a competition enrollment.
     * Existing Candidate.code values are preserved, but no new legacy writes are allowed.
     */
    @PostMapping("/generateCodes")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String generateCodes() {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.GONE,
                "Legacy code generation is retired; use competition enrollment codes");
    }

    @GetMapping("/enrollmentCodes")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String enrollmentCodes(Model model, Authentication authentication,
                                  @RequestParam(name = "competitionId", required = false) Long competitionId) {
        String username = authentication.getName();
        List<InfoConcour> owned = anonymizationService.ownedCompetitions(username);
        model.addAttribute("competitions", owned);
        if (competitionId != null || !owned.isEmpty()) {
            Long selectedId = competitionId != null ? competitionId : owned.get(0).getId();
            // The service checks ownership before reading any identity mappings.
            var rows = anonymizationService.listCodes(selectedId, username);
            InfoConcour selected = owned.stream().filter(c -> c.getId().equals(selectedId))
                    .findFirst().orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.FORBIDDEN, "Competition owner required"));
            model.addAttribute("competition", selected);
            model.addAttribute("enrollmentCodes", rows);
            model.addAttribute("decisionsOpen", participation.decisionsOpen(selected));
            model.addAttribute("attendanceAvailable", participation.attendanceAvailable(selected));
        }
        return "VDEnrollmentCodes";
    }

    @PostMapping("/assignEnrollmentCodes")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String assignEnrollmentCodes(@RequestParam("competitionId") Long competitionId,
                                        Authentication authentication) {
        anonymizationService.assignCodes(competitionId, authentication.getName());
        return "redirect:/vd/enrollmentCodes?competitionId=" + competitionId;
    }

    @PostMapping("/reviewEligibility")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String reviewEligibility(@RequestParam("competitionId") Long competitionId,
                                    @RequestParam("enrollmentId") Long enrollmentId,
                                    @RequestParam("decision") CompetitionEnrollment.Eligibility decision,
                                    Authentication authentication) {
        participation.review(competitionId, enrollmentId, authentication.getName(), decision);
        return "redirect:/vd/enrollmentCodes?competitionId=" + competitionId;
    }

    @PostMapping("/recordAttendance")
    @PreAuthorize("hasRole('ROLE_VD')")
    public String recordAttendance(@RequestParam("competitionId") Long competitionId,
                                   @RequestParam("enrollmentId") Long enrollmentId,
                                   @RequestParam("decision") CompetitionEnrollment.Attendance decision,
                                   Authentication authentication) {
        participation.attend(competitionId, enrollmentId, authentication.getName(), decision);
        return "redirect:/vd/enrollmentCodes?competitionId=" + competitionId;
    }

    @GetMapping("/getVDs")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String getVDs(Model model,
                               @RequestParam(name = "page",defaultValue = "0") int page,
                               @RequestParam(name = "size",defaultValue = "5") int size,
                               @RequestParam(name = "keyword",defaultValue = "") String keyword) {
        Page<VD> pageVD=vdRepo.findByNomContains(keyword, PageRequest.of(page,size));
        model.addAttribute("ListVDs",pageVD.getContent());
        model.addAttribute("pages",new int[pageVD.getTotalPages()]);
        model.addAttribute("currentPage",page);
        model.addAttribute("keyword",keyword);

        return "AdminVD";
    }

    @GetMapping("/editVD")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String editVD(Model model, @RequestParam("id") Long id) {
        model.addAttribute("vd", staffProfiles.viceDeanForm(id));
        return "AdminVDEdit";
    }

    @PostMapping("/saveEditedVD")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String saveEditedVD(
            @Valid @ModelAttribute("vd") StaffProfileForm vd,
            BindingResult bindingResult) {
        staffProfiles.viceDeanForm(vd.getId());
        if (bindingResult.hasErrors()) return "AdminVDEdit";
        try {
            staffProfiles.updateViceDean(vd);
        } catch (StaffProfileService.UsernameAlreadyUsedException ex) {
            bindingResult.rejectValue("username", "duplicate", "Username already exists");
            return "AdminVDEdit";
        }
        return "redirect:/vd/getVDs";
    }


}











