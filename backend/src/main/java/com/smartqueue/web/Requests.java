package com.smartqueue.web;
import jakarta.validation.constraints.*;

public final class Requests {
    private Requests() {}
    public record Login(@NotBlank String email, @NotBlank String password) {}
    public record RegisterCustomer(@NotBlank @Size(max = 100) String name, @NotBlank @Email String email, String phone,
                                   @NotBlank @Size(min = 6, max = 100, message = "Password must be at least 6 characters") String password) {}
    public record RegisterOrg(@NotBlank @Size(max = 150) String organizationName, String type, String address, String phone,
                              @NotBlank String adminName, @NotBlank @Email String email,
                              @NotBlank @Size(min = 6, max = 100, message = "Password must be at least 6 characters") String password) {}
    public record TakeToken(@NotNull Long serviceId) {}
    public record WalkIn(@NotNull Long serviceId, @Size(max = 100, message = "Name is too long") String name) {}
    public record Book(@NotNull Long serviceId, @NotBlank String slotStart) {}
    public record FeedbackReq(@Min(1) @Max(5) int serviceQuality, @Min(1) @Max(5) int waitingExperience,
                              @Min(1) @Max(5) int staffBehaviour, @Size(max = 1000) String comment) {}
    public record Transfer(@NotNull Long serviceId) {}

    public record OrgUpdate(@NotBlank String name, String type, String address, String phone, String openTime, String closeTime,
                            @Min(0) @Max(50) Integer approachingThreshold, @Min(0) Integer maxQueueSize,
                            @Min(1) @Max(10) Integer maxActiveTokensPerCustomer) {}
    public record DeptReq(@NotBlank String name, String description, Long branchId) {}
    public record BranchReq(@NotBlank String name, String address, String phone, Double latitude, Double longitude,
                            String openTime, String closeTime, Boolean active) {}
    public record ServiceReq(@NotNull Long departmentId, @NotBlank String name, @NotBlank @Size(max = 3) String prefix,
                             @Min(1) @Max(240) Integer defaultServiceMinutes, @Min(5) @Max(240) Integer slotMinutes,
                             @Min(1) @Max(100) Integer slotCapacity, Boolean active) {}
    public record CounterReq(@NotNull @Min(1) Integer number, String name, Long branchId, Long departmentId, Long staffId, Boolean active) {}
    public record StaffReq(@NotBlank String name, @NotBlank @Email String email, String phone, String password, Boolean active) {}
}
