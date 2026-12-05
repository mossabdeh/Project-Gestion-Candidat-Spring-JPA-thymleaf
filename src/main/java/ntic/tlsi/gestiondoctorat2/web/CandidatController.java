package ntic.tlsi.gestiondoctorat2.web;


import jakarta.validation.Valid;

import ntic.tlsi.gestiondoctorat2.entities.*;

import ntic.tlsi.gestiondoctorat2.repo.*;
import ntic.tlsi.gestiondoctorat2.service.CandidateResultsReadService;
import ntic.tlsi.gestiondoctorat2.service.CompetitionEnrollmentService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.Date;
import java.util.List;
import java.util.Optional;


@Controller
@RequestMapping("/candidat")
public class CandidatController extends BaseController{


    private final CandidatRepo candidatRepo;
    private final InfoConRepo conRepo;
    private final CandidatProfileService profileService;
    private final CandidateResultsReadService resultsReadService;
    private final CompetitionEnrollmentService enrollmentService;
    @org.springframework.beans.factory.annotation.Autowired
    private ntic.tlsi.gestiondoctorat2.service.EnrollmentParticipationService participation;

    public CandidatController(CandidatRepo candidatRepo, InfoConRepo conRepo,
                              CandidatProfileService profileService,
                              CandidateResultsReadService resultsReadService,
                              CompetitionEnrollmentService enrollmentService) {
        this.candidatRepo = candidatRepo;
        this.conRepo = conRepo;
        this.profileService = profileService;
        this.resultsReadService = resultsReadService;
        this.enrollmentService = enrollmentService;
    }

    private Optional<InfoConcour> chosenCompetition(Long competitionId) {
        if (competitionId == null) return conRepo.findTopByOrderByIdDesc();
        return Optional.of(conRepo.findById(competitionId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Competition not found")));
    }

    @GetMapping("/getConcourInfo")
    @PreAuthorize("hasRole('ROLE_CANDIDAT')")
    public String GetConcourInfo(Model model, Authentication authentication,
                                    @RequestParam(name = "competitionId", required = false) Long competitionId) {
        model.addAttribute("competitions", conRepo.findAll(org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC, "id")));
        chosenCompetition(competitionId).ifPresent(competition -> {
            model.addAttribute("lastConcour", competition);
            model.addAttribute("enrolled", enrollmentService.isRegistered(
                    competition.getId(), authentication.getName()));
            model.addAttribute("registrationOpen", enrollmentService.registrationOpen(competition));
            participation.candidateStatus(competition.getId(), authentication.getName())
                    .ifPresent(status -> model.addAttribute("participationStatus", status));
        });
        return "CandidatConcourInfo";
    }

    @PostMapping("/register")
    @PreAuthorize("hasRole('ROLE_CANDIDAT')")
    public String registerForCompetition(@RequestParam("competitionId") Long competitionId,
                                         Authentication authentication) {
        enrollmentService.register(competitionId, authentication.getName());
        return "redirect:/candidat/getConcourInfo?competitionId=" + competitionId;
    }


    @GetMapping("/getCandidats")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String getCandidats(Model model,
                            @RequestParam(name = "page",defaultValue = "0") int page,
                            @RequestParam(name = "size",defaultValue = "5") int size,
                            @RequestParam(name = "keyword",defaultValue = "") String keyword) {
        Page<Candidat> pageCandidats=candidatRepo.findByNomContains(keyword, PageRequest.of(page,size));
        model.addAttribute("ListCandidats",pageCandidats.getContent());
        model.addAttribute("pages",new int[pageCandidats.getTotalPages()]);
        model.addAttribute("currentPage",page);
        model.addAttribute("keyword",keyword);

        return "AdminCandidat";
    }

    @GetMapping("/test")
    public String test(Authentication authentication,Model model){
        model.addAttribute("username",authentication.getName());
        return "Test";

    }

    @GetMapping("/CandidatAdd")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String AdminCandidatAdd(Model model){
        model.addAttribute("candidat",new Candidat());
        return "AdminCandidatAdd";
    }

    @PostMapping("/saveCandidat")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String saveCandidat(Model model , @Valid Candidat candidat , BindingResult bindingResult){
        if (bindingResult.hasErrors()) return "AdminCandidatAdd";
        // Check if username already exists
        if (candidatRepo.existsByUsername(candidat.getUsername())) {
            bindingResult.rejectValue("username", "error.candidat", "Username already exists");
            return "AdminCandidatAdd";
        }
        candidat.setTypeRole(Role.CANDIDAT);
       // candidat.setDateNaissance(new Date());
        // Set the password as the same value as the username
        //candidat.setPassword(candidat.getUsername());
        candidatRepo.save(candidat);
        return "redirect:/candidat/getCandidats";
    }

    @PostMapping("/delete")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String deleteCandidat(@RequestParam("id") Long id,
                                @RequestParam(name = "keyword", defaultValue = "") String keyword,
                                @RequestParam(name = "page", defaultValue = "0") int page) {
        // Only delete an account belonging to this role, never an account with
        // the same ID from another user type.
        Candidat account = candidatRepo.findCandidatOptionalById(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Candidat not found"));
        candidatRepo.delete(account);
        return "redirect:/candidat/getCandidats?page=" + page + "&keyword=" +
                org.springframework.web.util.UriUtils.encodeQueryParam(keyword, java.nio.charset.StandardCharsets.UTF_8);
    }

    @GetMapping("/editCandidat")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String editCandidat(Model model, @RequestParam("id") Long id,
                               @RequestParam(name = "page", required = false) Integer page,
                               @RequestParam(name = "keyword", required = false) String keyword) {
        Candidat existing = candidatRepo.findCandidatOptionalById(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Candidate not found"));
        model.addAttribute("candidat", CandidatProfileForm.from(existing));
        model.addAttribute("page", page);
        model.addAttribute("keyword", keyword);
        return "AdminCandidatEdit";
    }

    @PostMapping("/saveEditedCandidat")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public String saveEditedCandidat(
            @Valid @ModelAttribute("candidat") CandidatProfileForm candidat,
            BindingResult bindingResult,
            Model model,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "keyword", required = false) String keyword) {
        if (candidat.getId() == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Candidate ID is required");
        }
        model.addAttribute("page", page);
        model.addAttribute("keyword", keyword);
        if (bindingResult.hasErrors()) {
            return "AdminCandidatEdit";
        }
        try {
            profileService.updateProfile(candidat);
        } catch (CandidatProfileService.UsernameAlreadyUsedException ex) {
            bindingResult.rejectValue("username", "error.candidat", "Username already exists");
            return "AdminCandidatEdit";
        }

        if (page == null && (keyword == null || keyword.isEmpty())) {
            return "redirect:/candidat/getCandidats";
        }
        String encodedKeyword = org.springframework.web.util.UriUtils.encodeQueryParam(
                keyword == null ? "" : keyword, java.nio.charset.StandardCharsets.UTF_8);
        return "redirect:/candidat/getCandidats?page=" + (page == null ? 0 : page)
                + "&keyword=" + encodedKeyword;
    }

    @GetMapping("/ResultatCandidat")
    public String ResultatCandidats(Model model, Authentication authentication,
                                   @RequestParam(name = "competitionId", required = false) Long competitionId) {
        model.addAttribute("competitions", conRepo.findAll(org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC, "id")));
        model.addAttribute("selectedCompetitionId", competitionId);
        model.addAttribute("results", resultsReadService.readFor(authentication.getName(), competitionId));
        return "CandidatResultats";
    }
    }












