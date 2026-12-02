package com.suncare.clinic.modules.account.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.account.dto.PersonalProfileResponse;
import com.suncare.clinic.modules.account.dto.StaffSummaryResponse;
import com.suncare.clinic.modules.account.repository.PersonalProfileRepository;
import com.suncare.clinic.modules.account.repository.StaffManagementRepository;
import com.suncare.clinic.modules.media.service.CloudinaryAvatarClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.function.Function;

@Service
public class ProfileAvatarService {
    private static final Logger LOG = LoggerFactory.getLogger(ProfileAvatarService.class);
    private final PersonalProfileRepository profiles;
    private final PersonalProfileService profileService;
    private final StaffManagementService staffService;
    private final StaffManagementRepository staff;
    private final CloudinaryAvatarClient cloudinary;
    private final TransactionTemplate transaction;

    public ProfileAvatarService(PersonalProfileRepository profiles, PersonalProfileService profileService,
                                CloudinaryAvatarClient cloudinary, PlatformTransactionManager transactions,
                                StaffManagementService staffService, StaffManagementRepository staff) {
        this.profiles = profiles;
        this.profileService = profileService;
        this.cloudinary = cloudinary;
        this.staffService = staffService;
        this.staff = staff;
        this.transaction = new TransactionTemplate(transactions);
    }

    public PersonalProfileResponse replace(CurrentAccountResponse account, MultipartFile file, String version) {
        byte[] expected = PersonalProfileService.decodeVersion(version);
        var profile = profileService.get(account);
        if (!Arrays.equals(expected, PersonalProfileService.decodeVersion(profile.version()))) throw changed();
        return save(file, asset -> {
            var updated = profiles.replaceAvatar(account.accountId(), account.accountType(), expected, asset);
            return updated == null ? null : new SavedAvatar<>(updated.previousId(), profileService.get(account));
        });
    }

    public StaffSummaryResponse replaceStaff(CurrentAccountResponse admin, long accountId, MultipartFile file, String version) {
        staffService.requireAdmin(admin);
        byte[] expected = PersonalProfileService.decodeVersion(version);
        transaction.executeWithoutResult(tx -> {
            staffService.requireTarget(admin, accountId);
            if (!Arrays.equals(expected, PersonalProfileService.decodeVersion(staffSummary(accountId).version()))) throw changed();
        });
        return save(file, asset -> {
            staffService.requireTarget(admin, accountId);
            var updated = profiles.replaceAvatar(accountId, "STAFF", expected, asset, false);
            if (updated == null) return null;
            staff.audit(admin.accountId(), "STAFF_AVATAR_UPDATED", accountId, "avatar updated");
            return new SavedAvatar<>(updated.previousId(), staffSummary(accountId));
        });
    }

    private StaffSummaryResponse staffSummary(long accountId) {
        return staff.listStaff().stream().filter(person -> person.accountId() == accountId).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STAFF_NOT_FOUND", "Không tìm thấy tài khoản nhân viên."));
    }

    private <T> T save(MultipartFile file, Function<CloudinaryAvatarClient.Asset, SavedAvatar<T>> persist) {
        if (file.getSize() > 5 * 1024 * 1024) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "AVATAR_TOO_LARGE", "Ảnh đại diện tối đa 5 MiB.");
        }
        byte[] contents;
        try {
            contents = file.getBytes();
        } catch (IOException e) {
            throw invalidImage();
        }
        var asset = cloudinary.upload(contents, imageExtension(contents));
        SavedAvatar<T> saved;
        try {
            saved = transaction.execute(tx -> persist.apply(asset));
        } catch (RuntimeException failure) {
            LOG.warn("Avatar persistence failed; verify Cloudinary asset {} before cleanup", asset.publicId());
            throw failure;
        }
        if (saved == null) {
            cleanup(asset.publicId());
            throw changed();
        }
        cleanup(saved.previousId());
        return saved.profile();
    }

    private void cleanup(String id) {
        if (id == null) return;
        try {
            if (!profiles.avatarReferenced(id)) cloudinary.destroy(id);
        } catch (RuntimeException failure) {
            LOG.warn("Avatar cleanup pending for Cloudinary asset {}", id);
        }
    }

    private static String imageExtension(byte[] contents) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(contents))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidImage();
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) throw invalidImage();
                reader.setInput(input, true, true);
                if (reader.getWidth(0) > 4096 || reader.getHeight(0) > 4096) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "AVATAR_DIMENSIONS", "Ảnh đại diện tối đa 4.096 px mỗi chiều.");
                }
                if (reader.read(0) == null) throw invalidImage();
                return "PNG".equalsIgnoreCase(format) ? "png" : "jpg";
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw invalidImage();
        }
    }

    private static ApiException invalidImage() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_AVATAR", "Chọn ảnh JPEG hoặc PNG hợp lệ.");
    }

    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "PROFILE_CHANGED", "Hồ sơ đã thay đổi. Hãy tải lại trước khi lưu.");
    }

    private record SavedAvatar<T>(String previousId, T profile) {}
}
