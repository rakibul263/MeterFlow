package com.meterflow.reporting.api;

import com.meterflow.customer.api.AuthResponse;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationOnboardingApi;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.RegisterRequest;
import com.meterflow.identity.api.LoginRequest;
import com.meterflow.identity.api.LoginResponse;
import com.meterflow.identity.api.UiAuthenticationApi;
import com.meterflow.identity.api.UserSummary;
import com.meterflow.reporting.application.UiSessionContextService;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.exception.MeterFlowException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.UUID;

/**
 * Browser session authentication controller binding HttpOnly server sessions backed by
 * {@link UiAuthenticationApi} and {@link OrganizationOnboardingApi} without exposing tokens to JS storage.
 */
@Controller
public class UiAuthController {

    private final UiAuthenticationApi uiAuthenticationApi;
    private final OrganizationOnboardingApi onboardingApi;
    private final OrganizationAccessApi organizationAccessApi;
    private final CurrentActorAccessor currentActorAccessor;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    public UiAuthController(
            UiAuthenticationApi uiAuthenticationApi,
            OrganizationOnboardingApi onboardingApi,
            OrganizationAccessApi organizationAccessApi,
            CurrentActorAccessor currentActorAccessor
    ) {
        this.uiAuthenticationApi = uiAuthenticationApi;
        this.onboardingApi = onboardingApi;
        this.organizationAccessApi = organizationAccessApi;
        this.currentActorAccessor = currentActorAccessor;
    }

    @GetMapping("/")
    public String home(HttpSession session) {
        var actorOpt = currentActorAccessor.getOptionalActor();
        if (actorOpt.isEmpty()) {
            return "redirect:/login";
        }
        return resolveHomeRedirect(actorOpt.get(), session);
    }

    @GetMapping("/login")
    public String loginPage(
            @RequestParam(required = false) String expired,
            @RequestParam(required = false) String loggedOut,
            Model model
    ) {
        if (currentActorAccessor.getOptionalActor().isPresent()) {
            return "redirect:/";
        }
        model.addAttribute("expired", expired != null);
        model.addAttribute("loggedOut", loggedOut != null);
        return "auth/login";
    }

    @PostMapping("/login")
    public String performLogin(
            @RequestParam String email,
            @RequestParam String password,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model
    ) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            model.addAttribute("errorMessage", "Email address and password are required.");
            model.addAttribute("email", email);
            return "auth/login";
        }
        try {
            LoginResponse login = uiAuthenticationApi.login(
                    new LoginRequest(email.trim(), password), request.getRemoteAddr());
            bindAuthenticatedSession(login.user(), login.tokens().refreshToken(), null, request, response);
            var actor = new AuthenticatedActor(login.user().id(), login.user().email(), login.user().platformRole());
            return resolveHomeRedirect(actor, request.getSession(false));
        } catch (MeterFlowException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("email", email);
            return "auth/login";
        }
    }

    @GetMapping("/register")
    public String registerPage() {
        if (currentActorAccessor.getOptionalActor().isPresent()) {
            return "redirect:/";
        }
        return "auth/register";
    }

    @PostMapping("/register")
    public String performRegister(
            @RequestParam String firstName,
            @RequestParam String lastName,
            @RequestParam String email,
            @RequestParam String password,
            @RequestParam String organizationName,
            @RequestParam(required = false) String organizationSlug,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model
    ) {
        try {
            AuthResponse registered = onboardingApi.register(new RegisterRequest(
                    firstName,
                    lastName,
                    email,
                    password,
                    organizationName,
                    (organizationSlug == null || organizationSlug.isBlank()) ? null : organizationSlug.trim()
            ), request.getRemoteAddr());
            bindAuthenticatedSession(
                    registered.user(),
                    registered.tokens().refreshToken(),
                    registered.organization().id(),
                    request,
                    response
            );
            return "redirect:/admin";
        } catch (MeterFlowException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("firstName", firstName);
            model.addAttribute("lastName", lastName);
            model.addAttribute("email", email);
            model.addAttribute("organizationName", organizationName);
            model.addAttribute("organizationSlug", organizationSlug);
            return "auth/register";
        }
    }

    @PostMapping("/logout")
    public String performLogout(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            Object rawRefresh = session.getAttribute(UiSessionContextService.SESSION_REFRESH_TOKEN);
            if (rawRefresh instanceof String rt && !rt.isBlank()) {
                try {
                    uiAuthenticationApi.logout(rt, request.getRemoteAddr());
                } catch (RuntimeException ignored) {
                }
            }
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        Cookie clearCookie = new Cookie("METERFLOW_SESSION", "");
        clearCookie.setPath("/");
        clearCookie.setMaxAge(0);
        clearCookie.setHttpOnly(true);
        response.addCookie(clearCookie);
        return "redirect:/login?loggedOut=true";
    }

    @PostMapping("/ui/context/organization")
    public String switchOrganization(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String returnTo,
            HttpServletRequest request
    ) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        if (organizationAccessApi.findActiveOrganizationIds(actor.userId()).contains(organizationId)) {
            HttpSession session = request.getSession(true);
            session.setAttribute(UiSessionContextService.SESSION_ACTIVE_ORG_ID, organizationId.toString());
            if (customerId != null && !customerId.isBlank()) {
                try {
                    UUID.fromString(customerId.trim());
                    session.setAttribute(UiSessionContextService.SESSION_ACTIVE_CUSTOMER_ID, customerId.trim());
                } catch (IllegalArgumentException ignored) {
                }
            } else {
                session.removeAttribute(UiSessionContextService.SESSION_ACTIVE_CUSTOMER_ID);
            }
        }
        if (returnTo != null && returnTo.startsWith("/") && !returnTo.startsWith("//")) {
            return "redirect:" + returnTo;
        }
        return "redirect:/";
    }

    @GetMapping("/unauthorized")
    public String unauthorized(HttpServletResponse response) {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        return "error/unauthorized";
    }

    @GetMapping("/forbidden")
    public String forbidden(HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        var actorOpt = currentActorAccessor.getOptionalActor();
        model.addAttribute("authenticated", actorOpt.isPresent());
        return "error/forbidden";
    }

    @GetMapping("/session-expired")
    public String sessionExpired(HttpServletResponse response) {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        return "error/session-expired";
    }

    private void bindAuthenticatedSession(
            UserSummary user,
            String refreshToken,
            UUID defaultOrgId,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        HttpSession oldSession = request.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        HttpSession session = request.getSession(true);
        if (refreshToken != null) {
            session.setAttribute(UiSessionContextService.SESSION_REFRESH_TOKEN, refreshToken);
        }
        if (defaultOrgId != null) {
            session.setAttribute(UiSessionContextService.SESSION_ACTIVE_ORG_ID, defaultOrgId.toString());
        } else {
            List<UUID> orgs = organizationAccessApi.findActiveOrganizationIds(user.id());
            if (!orgs.isEmpty()) {
                session.setAttribute(UiSessionContextService.SESSION_ACTIVE_ORG_ID, orgs.get(0).toString());
            }
        }

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        var authority = new SimpleGrantedAuthority("ROLE_" + user.platformRole().name());
        var actor = new AuthenticatedActor(user.id(), user.email(), user.platformRole());
        var auth = new UsernamePasswordAuthenticationToken(actor, null, List.of(authority));
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }

    private String resolveHomeRedirect(AuthenticatedActor actor, HttpSession session) {
        if (actor.platformRole() == PlatformRole.PLATFORM_ADMIN) {
            return "redirect:/admin";
        }
        List<UUID> orgs = organizationAccessApi.findActiveOrganizationIds(actor.userId());
        if (orgs.isEmpty()) {
            return "redirect:/unauthorized";
        }
        UUID targetOrg = orgs.get(0);
        if (session != null && session.getAttribute(UiSessionContextService.SESSION_ACTIVE_ORG_ID) instanceof String s) {
            try {
                UUID parsed = UUID.fromString(s);
                if (orgs.contains(parsed)) {
                    targetOrg = parsed;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        OrganizationRole role = organizationAccessApi.findOrganization(targetOrg)
                .map(o -> o.currentUserRole())
                .orElse(OrganizationRole.VIEWER);
        return role == OrganizationRole.VIEWER ? "redirect:/portal" : "redirect:/admin";
    }
}
