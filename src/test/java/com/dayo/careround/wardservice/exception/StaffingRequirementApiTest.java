package com.dayo.careround.wardservice.exception;

import com.dayo.careround.wardservice.controllers.StaffingRequirementController;
import com.dayo.careround.wardservice.data.models.enums.StaffingRole;
import com.dayo.careround.wardservice.data.models.enums.StaffingScope;
import com.dayo.careround.wardservice.dto.response.StaffingRequirementResponse;
import com.dayo.careround.wardservice.services.StaffingRequirementService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StaffingRequirementApiTest {

    private final StaffingRequirementService service = mock(StaffingRequirementService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new StaffingRequirementController(service))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void aDuplicateIs409() throws Exception {
        when(service.create(any())).thenThrow(new DuplicateStaffingRequirementException("exists"));
        mvc.perform(post("/api/v1/staffing-requirements").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"HOSPITAL_DEFAULT\",\"role\":\"NURSE\",\"shiftId\":\"" + UUID.randomUUID() + "\",\"ratio\":4,\"floor\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    void theListCarriesTheShiftId() throws Exception {
        UUID shift = UUID.randomUUID();
        when(service.list()).thenReturn(List.of(new StaffingRequirementResponse(UUID.randomUUID(), StaffingScope.HOSPITAL_DEFAULT,
                null, StaffingRole.NURSE, "Morning", 4, 1, shift)));
        mvc.perform(get("/api/v1/staffing-requirements")).andExpect(status().isOk()).andExpect(jsonPath("$[0].shiftId").value(shift.toString()));
    }

    @Test
    void listingAndCreatingNeedTheSameAdminPermission() throws Exception {
        String list = StaffingRequirementController.class.getMethod("list").getAnnotation(PreAuthorize.class).value();
        assertThat(list).contains("hasRole('ADMIN')").contains("PERM_MANAGE_SYSTEM_CONFIG");
        for (var m : StaffingRequirementController.class.getDeclaredMethods()) {
            if (m.getName().equals("create")) assertThat(m.getAnnotation(PreAuthorize.class).value()).isEqualTo(list);
        }
    }
}
