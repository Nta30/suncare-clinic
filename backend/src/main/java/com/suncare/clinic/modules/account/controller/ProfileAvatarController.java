package com.suncare.clinic.modules.account.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.account.dto.PersonalProfileResponse;
import com.suncare.clinic.modules.account.dto.StaffSummaryResponse;
import com.suncare.clinic.modules.account.service.ProfileAvatarService;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class ProfileAvatarController {
    private final ProfileAvatarService service;

    public ProfileAvatarController(ProfileAvatarService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/accounts/profile/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PersonalProfileResponse replace(@AuthenticationPrincipal CurrentAccountResponse account,
                                           @RequestParam MultipartFile file, @RequestParam String version) {
        return service.replace(account, file, version);
    }

    @PostMapping(path = "/api/admin/staff/{accountId}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public StaffSummaryResponse replaceStaff(@AuthenticationPrincipal CurrentAccountResponse admin,
            @PathVariable long accountId, @RequestParam MultipartFile file, @RequestParam String version) {
        return service.replaceStaff(admin, accountId, file, version);
    }
}
