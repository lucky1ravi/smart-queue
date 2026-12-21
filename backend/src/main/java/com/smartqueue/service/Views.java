package com.smartqueue.service;
import java.time.Instant;

/** JSON view models returned by the REST API. */
public final class Views {
    private Views() {}

    /** What the customer sees on the "MY TOKEN" screen. */
    public record TokenView(Long id, String code, String status, String type, Long orgId, String orgName, String branchName,
                            String departmentName, String serviceName, Integer position, int peopleAhead,
                            int estimatedWaitMinutes, String predictionSource, int activeCounters,
                            Integer counterNumber, String nowServing, Instant createdAt, Instant calledAt,
                            Instant completedAt, boolean feedbackGiven) {}

    /** What staff see in their queue list. */
    public record StaffTokenView(Long id, String code, String serviceName, String customerName, String status,
                                 String type, boolean priority, long waitedMinutes, Instant createdAt,
                                 Integer counterNumber, String note) {}

    public record ServiceInfo(Long id, String name, String prefix, int waiting, int activeCounters,
                              int estimatedWaitMinutes, String predictionSource, double avgServiceMinutes) {}
    public record DepartmentInfo(Long id, String name, String description, int waiting, int activeCounters,
                                 java.util.List<ServiceInfo> services) {}
}
