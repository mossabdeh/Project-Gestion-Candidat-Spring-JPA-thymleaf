package ntic.tlsi.gestiondoctorat2;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StaffPortalUiTests {
    @Autowired MockMvc mvc;

    private String portal(String path) throws Exception {
        String html = mvc.perform(get(path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("candidate-header"), path);
        assertTrue(html.contains("/css/candidate.css"), path);
        assertTrue(html.contains("name=\"_csrf\""), path);
        assertFalse(html.contains("href=\"\""), path);
        assertFalse(html.contains("/vendor/glightbox"), path);
        assertFalse(html.contains("/js/main.js"), path);
        return html;
    }

    @Test
    @WithMockUser(username = "ui-vd", roles = "VD")
    void viceDeanUsesSharedNavigationAndForms() throws Exception {
        String home = portal("/vdPage");
        assertTrue(home.contains("candidate-profile"));
        assertTrue(home.contains("/vd/InfoConcourAdd"));
        assertTrue(home.contains("/vd/enrollmentCodes"));
        assertFalse(home.contains("/cfd/enrollmentPapers"));
        portal("/vd/InfoConcourAdd");
        portal("/vd/enrollmentCodes");
    }

    @Test
    @WithMockUser(username = "ui-cfd", roles = "CFD")
    void cfdUsesSharedNavigationAndWorkflows() throws Exception {
        String home = portal("/cfdPage");
        assertTrue(home.contains("candidate-profile"));
        assertTrue(home.contains("/cfd/enrollmentPapers"));
        assertTrue(home.contains("/cfd/enrollmentResults"));
        assertFalse(home.contains("/vd/InfoConcourAdd"));
        portal("/cfd/enrollmentPapers");
        portal("/cfd/enrollmentResults");
    }

    @Test
    @WithMockUser(username = "ui-teacher", roles = "ENSEIGNANT")
    void teacherUsesSharedNavigationAndGrading() throws Exception {
        String home = portal("/enseignantPage");
        assertTrue(home.contains("candidate-profile"));
        assertTrue(home.contains("/enseignant/enrollmentGrades"));
        assertFalse(home.contains("/cfd/enrollmentResults"));
        portal("/enseignant/enrollmentGrades");
    }
}
