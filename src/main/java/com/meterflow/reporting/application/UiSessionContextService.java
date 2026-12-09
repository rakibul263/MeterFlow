package com.meterflow.reporting.application;

import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationPermissionPolicy;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.notification.api.NotificationQueryApi;
import com.meterflow.reporting.infrastructure.ReportingJdbcRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Resolves authenticated Thymeleaf workspace context, active organization selection from server
 * HttpSession, fine-grained RBAC flags, and tracked customer context without exposing raw tokens.
 */
@Service
public class UiSessionContextService {

    public static final String SESSION_ACTIVE_ORG_ID = "METERFLOW_ACTIVE_ORG_ID";
    public static final String SESSION_ACTIVE_CUSTOMER_ID = "METERFLOW_ACTIVE_CUSTOMER_ID";
    public static final String SESSION_REFRESH_TOKEN = "METERFLOW_REFRESH_TOKEN";

    private final CurrentActorAccessor currentActorAccessor;
    private final OrganizationAccessApi organizationAccessApi;
    private final NotificationQueryApi notificationQueryApi;
    private final ReportingJdbcRepository jdbcRepository;

    public UiSessionContextService(
            CurrentActorAccessor currentActorAccessor,
            OrganizationAccessApi organizationAccessApi,
            NotificationQueryApi notificationQueryApi,
            ReportingJdbcRepository jdbcRepository
    ) {
        this.currentActorAccessor = currentActorAccessor;
        this.organizationAccessApi = organizationAccessApi;
        this.notificationQueryApi = notificationQueryApi;
        this.jdbcRepository = jdbcRepository;
    }

    public UiWorkspaceContext requireAdminWorkspace(HttpSession session, String orgParam, UUID customerParam) {
        UiWorkspaceContext ctx = resolveWorkspace(session, orgParam, customerParam);
        if (!ctx.canAccessAdmin()) {
            throw new AccessDeniedException("Role " + (ctx.role() != null ? ctx.role() : "NONE")
                    + " is not permitted to access MeterFlow Admin Dashboard.");
        }
        return ctx;
    }

    public UiWorkspaceContext requireCustomerWorkspace(HttpSession session, String orgParam, UUID customerParam) {
        return resolveWorkspace(session, orgParam, customerParam);
    }

    public UiWorkspaceContext resolveWorkspace(HttpSession session, String orgParam, UUID customerParam) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        List<UUID> memberOrgIds = organizationAccessApi.findActiveOrganizationIds(actor.userId());

        List<OrganizationSummary> organizations = new ArrayList<>();
        for (UUID orgId : memberOrgIds) {
            organizationAccessApi.findOrganization(orgId).ifPresent(organizations::add);
        }

        UUID selectedOrgId = resolveSelectedOrganizationId(session, orgParam, memberOrgIds);
        OrganizationSummary activeOrg = null;
        OrganizationRole role = null;
        if (selectedOrgId != null) {
            role = organizationAccessApi.requirePermission(selectedOrgId, OrganizationPermission.ORG_READ);
            activeOrg = organizationAccessApi.requireActiveOrganization(selectedOrgId);
            if (session != null) {
                session.setAttribute(SESSION_ACTIVE_ORG_ID, selectedOrgId.toString());
            }
        } else if (actor.platformRole() != PlatformRole.PLATFORM_ADMIN) {
            throw new AccessDeniedException("Account is not assigned to an active organization.");
        }

        boolean isPlatformAdmin = actor.platformRole() == PlatformRole.PLATFORM_ADMIN;
        boolean canAccessAdmin = isPlatformAdmin || (role != null && role != OrganizationRole.VIEWER);
        boolean canBillingManage = role != null && OrganizationPermissionPolicy.hasPermission(role, OrganizationPermission.BILLING_MANAGE);
        boolean canIntegrationManage = role != null && OrganizationPermissionPolicy.hasPermission(role, OrganizationPermission.API_INTEGRATION_MANAGE);
        boolean canMemberManage = role != null && OrganizationPermissionPolicy.hasPermission(role, OrganizationPermission.MEMBER_READ);
        boolean canOrgUpdate = role != null && OrganizationPermissionPolicy.hasPermission(role, OrganizationPermission.ORG_UPDATE);

        UUID selectedCustomerId = resolveSelectedCustomerId(session, selectedOrgId, customerParam);
        long unreadNotifications = selectedOrgId != null
                ? notificationQueryApi.countUnreadNotifications(selectedOrgId, selectedCustomerId)
                : 0L;

        return new UiWorkspaceContext(
                actor,
                organizations,
                activeOrg,
                selectedOrgId,
                role,
                isPlatformAdmin,
                canAccessAdmin,
                canBillingManage,
                canIntegrationManage,
                canMemberManage,
                canOrgUpdate,
                selectedCustomerId,
                unreadNotifications
        );
    }

    private UUID resolveSelectedOrganizationId(HttpSession session, String orgParam, List<UUID> memberOrgIds) {
        if (orgParam != null && !orgParam.isBlank()) {
            try {
                UUID parsed = UUID.fromString(orgParam.trim());
                if (memberOrgIds.contains(parsed)) {
                    return parsed;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (session != null && session.getAttribute(SESSION_ACTIVE_ORG_ID) instanceof String raw) {
            try {
                UUID parsed = UUID.fromString(raw);
                if (memberOrgIds.contains(parsed)) {
                    return parsed;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return memberOrgIds.isEmpty() ? null : memberOrgIds.get(0);
    }

    private UUID resolveSelectedCustomerId(HttpSession session, UUID activeOrgId, UUID customerParam) {
        if (customerParam != null) {
            if (session != null) {
                session.setAttribute(SESSION_ACTIVE_CUSTOMER_ID, customerParam.toString());
            }
            return customerParam;
        }
        if (session != null && session.getAttribute(SESSION_ACTIVE_CUSTOMER_ID) instanceof String raw) {
            try {
                return UUID.fromString(raw);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (activeOrgId != null) {
            List<UUID> firstCustomer = jdbcRepository.findCustomerIdsPage(activeOrgId, null, null, 0, 1);
            if (!firstCustomer.isEmpty()) {
                return firstCustomer.get(0);
            }
        }
        return null;
    }

    public record UiWorkspaceContext(
            AuthenticatedActor actor,
            List<OrganizationSummary> organizations,
            OrganizationSummary activeOrganization,
            UUID activeOrganizationId,
            OrganizationRole role,
            boolean isPlatformAdmin,
            boolean canAccessAdmin,
            boolean canBillingManage,
            boolean canIntegrationManage,
            boolean canMemberManage,
            boolean canOrgUpdate,
            UUID selectedCustomerId,
            long unreadNotifications
    ) {
    }
}
