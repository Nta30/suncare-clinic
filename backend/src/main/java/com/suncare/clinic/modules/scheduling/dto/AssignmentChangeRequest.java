package com.suncare.clinic.modules.scheduling.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record AssignmentChangeRequest(
        @NotEmpty @Size(max=124) List<@NotNull @Valid Operation> operations,
        Boolean confirmNonFuture) {
    public record Operation(@NotBlank @Pattern(regexp="ADD|UPDATE|REMOVE") String operation,
                            @NotBlank @Size(max=100) String clientRef, Long assignmentId,
                            @Valid WorkAssignmentCreateRequest assignment, @Size(max=1000) String reason) { }
}
