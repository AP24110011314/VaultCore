package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.config.VaultCoreProperties;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.UserRepository;
import com.vaultcore.wallet.service.UserAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Handles browser authentication workflows: login, registration, password updates,
 * and clean 403 access-denied rendering. Never puts raw passwords back into templates
 * on error or renders demo credentials under the production profile.
 */
@Controller
public class AuthUiController {

    public record DemoAccountView(String label, String role, String email, String password) {
    }

    private final VaultCoreProperties properties;
    private final UserAuthService userAuthService;
    private final UserRepository userRepository;
    private final Environment environment;

    public AuthUiController(VaultCoreProperties properties,
                            UserAuthService userAuthService,
                            UserRepository userRepository,
                            Environment environment) {
        this.properties = properties;
        this.userAuthService = userAuthService;
        this.userRepository = userRepository;
        this.environment = environment;
    }

    @ModelAttribute("registrationEnabled")
    public boolean registrationEnabled() {
        return properties.getAuth().isRegistrationEnabled();
    }

    @ModelAttribute("securityEnabled")
    public boolean securityEnabled() {
        return true;
    }

    @GetMapping("/login")
    public String login(
            @RequestParam(required = false) String error,
            @RequestParam(required = false) String expired,
            @RequestParam(required = false) String logout,
            @RequestParam(required = false) String registered,
            @RequestParam(required = false) String next,
            Authentication authentication,
            Model model) {
        if (isAuthenticatedUser(authentication)) {
            return "redirect:/";
        }

        boolean isProd = environment.acceptsProfiles(Profiles.of("prod"));
        boolean isTest = environment.acceptsProfiles(Profiles.of("test"));
        List<DemoAccountView> demoAccounts = new ArrayList<>();
        if (!isProd && !isTest) {
            String seedPassword = properties.getSecurity().getSeedPassword();
            if (seedPassword != null && !seedPassword.isBlank()) {
                demoAccounts.add(new DemoAccountView("Aditi Singh", "USER", "aditisingh@gmail.com", seedPassword));
                demoAccounts.add(new DemoAccountView("Vihaan Verma", "USER", "vihaanverma@gmail.com", seedPassword));
            }
            String adminPassword = properties.getSecurity().getAdminPassword();
            if (adminPassword != null && !adminPassword.isBlank()) {
                demoAccounts.add(new DemoAccountView(
                        "Platform Administrator",
                        "ADMIN",
                        properties.getSecurity().getAdminEmail(),
                        adminPassword
                ));
            }
        }
        model.addAttribute("loginError", error != null);
        model.addAttribute("sessionExpired", expired != null);
        model.addAttribute("loggedOut", logout != null);
        model.addAttribute("registeredNotice", registered != null);
        model.addAttribute("nextUrl", (next != null && !next.isBlank()) ? next : null);
        model.addAttribute("demoAccounts", demoAccounts);
        model.addAttribute("activeNav", "login");
        return "login";
    }

    @GetMapping("/register")
    public String showRegister(Authentication authentication, Model model, HttpServletResponse response) {
        if (isAuthenticatedUser(authentication)) {
            return "redirect:/";
        }
        if (!properties.getAuth().isRegistrationEnabled()) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("activeNav", "error");
            return "error/403";
        }
        model.addAttribute("activeNav", "register");
        return "register";
    }

    @PostMapping("/register")
    public String submitRegister(@RequestParam(required = false) String name,
                                 @RequestParam(required = false) String email,
                                 @RequestParam(required = false) String password,
                                 @RequestParam(required = false) String confirmPassword,
                                 Model model,
                                 HttpServletResponse response) {
        if (!properties.getAuth().isRegistrationEnabled()) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("activeNav", "error");
            return "error/403";
        }

        String submittedName = name != null ? name.trim() : "";
        String submittedEmail = email != null ? email.trim() : "";
        model.addAttribute("submittedName", submittedName);
        model.addAttribute("submittedEmail", submittedEmail);
        model.addAttribute("activeNav", "register");

        if (password == null || !password.equals(confirmPassword)) {
            model.addAttribute("registerError", "Passwords do not match. Please enter the same password twice.");
            return "register";
        }

        try {
            userAuthService.registerUser(submittedName, submittedEmail, password);
            return "redirect:/login?registered";
        } catch (IllegalArgumentException ex) {
            model.addAttribute("registerError", ex.getMessage());
            return "register";
        }
    }

    @GetMapping("/account/password")
    public String showChangePassword(Authentication authentication, Model model) {
        attachCurrentUser(authentication, model);
        model.addAttribute("activeNav", "account");
        return "account-password";
    }

    @PostMapping("/account/password")
    public String submitChangePassword(@RequestParam(required = false) String currentPassword,
                                       @RequestParam(required = false) String newPassword,
                                       @RequestParam(required = false) String confirmPassword,
                                       Authentication authentication,
                                       HttpServletRequest request,
                                       Model model) {
        attachCurrentUser(authentication, model);
        model.addAttribute("activeNav", "account");

        if (newPassword == null || !newPassword.equals(confirmPassword)) {
            model.addAttribute("passwordError", "New passwords do not match. Please enter the same password twice.");
            return "account-password";
        }

        try {
            userAuthService.changePassword(authentication.getName(), currentPassword, newPassword);
            if (request.getSession(false) != null) {
                request.changeSessionId();
            }
            model.addAttribute("passwordSuccess", "Your password has been updated and your active session token was rotated.");
        } catch (IllegalArgumentException ex) {
            model.addAttribute("passwordError", ex.getMessage());
        }
        return "account-password";
    }

    @RequestMapping("/error/403")
    public String forbidden(Authentication authentication, Model model, HttpServletResponse response) {
        attachCurrentUser(authentication, model);
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        model.addAttribute("activeNav", "error");
        return "error/403";
    }

    private void attachCurrentUser(Authentication authentication, Model model) {
        if (!isAuthenticatedUser(authentication)) {
            return;
        }
        User user = userRepository.findByEmailIgnoreCase(authentication.getName()).orElse(null);
        if (user != null) {
            UserResponseDto dto = userAuthService.toDto(user);
            model.addAttribute("currentUser", dto);
            model.addAttribute("selectedUser", dto);
            model.addAttribute("selectedEmail", dto.email());
            model.addAttribute("showAdminNav", "ADMIN".equals(dto.role()));
        }
    }

    private boolean isAuthenticatedUser(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
