package com.vaultcore.wallet.controller;

import com.vaultcore.wallet.config.VaultCoreProperties;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.AuditReconciliationResponseDto;
import com.vaultcore.wallet.dto.response.BalanceHistoryPointDto;
import com.vaultcore.wallet.dto.response.ListTransactionResponseDto;
import com.vaultcore.wallet.dto.response.TransactionDetailResponseDto;
import com.vaultcore.wallet.dto.response.UserAssetBalanceResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.ResourceNotFoundException;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.UserRepository;
import com.vaultcore.wallet.service.TransactionService;
import com.vaultcore.wallet.service.UserAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class UiController {

    private final TransactionService transactionService;
    private final UserRepository userRepository;
    private final UserAuthService userAuthService;
    private final VaultCoreProperties properties;

    private static final Set<String> VALID_PALETTES = Set.of("aurora", "mint", "sunrise", "ocean");

    @Value("${vaultcore.ui.kit-enabled:true}")
    private boolean uiKitEnabled = true;

    @Value("${vaultcore.ui.palette:aurora}")
    private String configuredPalette = "aurora";

    public UiController(TransactionService transactionService,
            UserRepository userRepository,
            UserAuthService userAuthService,
            VaultCoreProperties properties) {
        this.transactionService = transactionService;
        this.userRepository = userRepository;
        this.userAuthService = userAuthService;
        this.properties = properties;
    }

    public static String normalizePalette(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return "aurora";
        }
        String norm = candidate.trim().toLowerCase(Locale.ROOT);
        return VALID_PALETTES.contains(norm) ? norm : "aurora";
    }

    @ModelAttribute("uiPalette")
    public String uiPalette(HttpServletRequest request) {
        if (uiKitEnabled && request != null && "/ui-kit".equals(request.getRequestURI())) {
            String preview = request.getParameter("palette");
            if (preview != null && !preview.isBlank()) {
                return normalizePalette(preview);
            }
        }
        return normalizePalette(configuredPalette);
    }

    @ModelAttribute("showAdminNav")
    public boolean showAdminNav() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return isAdminAuth(auth);
    }

    @ModelAttribute("securityEnabled")
    public boolean isSecurityEnabled() {
        return true;
    }

    @ModelAttribute("uiKitEnabled")
    public boolean isUiKitEnabled() {
        return uiKitEnabled;
    }

    @ModelAttribute("ui")
    public UiViewHelper uiViewHelper() {
        return new UiViewHelper();
    }

    public static final class UiViewHelper {
        public String friendlyAssetLabel(String code) {
            return UiController.friendlyAssetLabel(code);
        }

        public String assetIconName(String code) {
            return UiController.assetIconName(code);
        }

        public String friendlyTypeLabel(TransactionType type, String direction) {
            return UiController.friendlyTypeLabel(type, direction);
        }

        public String friendlyStatusLabel(com.vaultcore.wallet.enums.Status status) {
            return UiController.friendlyStatusLabel(status);
        }

        public String shortId(UUID id) {
            if (id == null)
                return "";
            String s = id.toString();
            return s.length() > 8 ? s.substring(0, 8) : s;
        }

        public String assetThemeKey(String code) {
            if (code == null || code.isBlank())
                return "gold";
            return switch (code.trim().toUpperCase(Locale.ROOT)) {
                case "GOLD_COINS" -> "gold";
                case "DIAMONDS" -> "diamond";
                case "LOYALTY_POINTS" -> "loyalty";
                default -> {
                    int bucket = Math.abs(code.trim().toUpperCase(Locale.ROOT).hashCode()) % 3;
                    yield bucket == 0 ? "gold" : (bucket == 1 ? "diamond" : "loyalty");
                }
            };
        }

        public String assetCardClass(String code) {
            return "asset-" + assetThemeKey(code);
        }

        public String assetChipClass(String code) {
            return "badge-asset-" + assetThemeKey(code);
        }

        public String assetStrokeVar(String code) {
            return "var(--asset-" + assetThemeKey(code) + "-stroke)";
        }

        public String assetFillVar(String code) {
            return "var(--asset-" + assetThemeKey(code) + ")";
        }

        public String activityIconName(TransactionType type) {
            if (type == null)
                return "info";
            return switch (type) {
                case TOPUP -> "plus";
                case BONUS -> "bonus";
                case SPEND -> "minus";
                case TRANSFER -> "transfer";
                case REVERSAL -> "reverse";
            };
        }
    }

    private static boolean isAdminAuth(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private UserResponseDto resolveCurrentUser(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            return null;
        }
        return userRepository.findByEmailIgnoreCase(auth.getName().trim())
                .map(userAuthService::toDto)
                .orElse(null);
    }

    /**
     * Resolves which wallet a read-only screen should display. Regular USER
     * accounts can ONLY
     * inspect their own wallet; passing ?email or ?viewAs for another user returns
     * null with
     * forbidden flag true. ADMIN accounts default to their own wallet and may pass
     * ?viewAs
     * (or ?email) to inspect another wallet in read-only mode.
     */
    private record ReadTargetResolution(UserResponseDto targetUser, boolean readOnlyView, boolean forbidden) {
    }

    private ReadTargetResolution resolveReadTarget(
            Authentication auth,
            UserResponseDto currentUser,
            String viewAsParam,
            String emailParam) {
        if (currentUser == null) {
            return new ReadTargetResolution(null, false, true);
        }
        boolean admin = isAdminAuth(auth);
        String requested = (viewAsParam != null && !viewAsParam.isBlank())
                ? viewAsParam.trim()
                : (emailParam != null && !emailParam.isBlank() ? emailParam.trim() : null);

        if (requested == null) {
            return new ReadTargetResolution(currentUser, false, false);
        }

        if (!admin) {
            if (!requested.equalsIgnoreCase(currentUser.email())) {
                return new ReadTargetResolution(currentUser, false, true);
            }
            return new ReadTargetResolution(currentUser, false, false);
        }

        if (requested.equalsIgnoreCase(currentUser.email())) {
            return new ReadTargetResolution(currentUser, false, false);
        }

        User viewTarget = userRepository.findByEmailIgnoreCase(requested)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return new ReadTargetResolution(userAuthService.toDto(viewTarget), true, false);
    }

    private void populateHeaderIdentity(Model model, Authentication auth, UserResponseDto currentUser,
            UserResponseDto targetUser, boolean readOnlyView) {
        boolean admin = isAdminAuth(auth);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("selectedUser", targetUser);
        model.addAttribute("selectedEmail", targetUser != null ? targetUser.email() : "");
        model.addAttribute("isReadOnlyView", readOnlyView);
        model.addAttribute("viewAsEmail", readOnlyView && targetUser != null ? targetUser.email() : null);
        if (admin) {
            model.addAttribute("users", transactionService.getAllUsers());
        } else {
            model.addAttribute("users", Collections.emptyList());
        }
    }

    public record SparklineData(
            String points,
            String areaPoints,
            boolean hasData,
            String lastDotX,
            String lastDotY,
            int pointCount,
            String summaryText) {
        public SparklineData(String points, int pointCount, String summaryText) {
            this(points, "", true, "176.0", "16.0", pointCount, summaryText);
        }
    }

    public record TrendChartPoint(
            String x,
            String y,
            long balanceAfter,
            long delta,
            String formattedBalance,
            String formattedDelta,
            String friendlyType,
            String createdAtIso,
            boolean isOrigin) {
    }

    public record YAxisTick(String y, String label) {
    }

    public record TrendChartData(
            String assetCode,
            String assetLabel,
            boolean hasData,
            String linePoints,
            String areaPoints,
            List<TrendChartPoint> points,
            List<YAxisTick> yTicks,
            long startBalance,
            long peakBalance,
            long currentBalance,
            String netDeltaText,
            boolean netPositive,
            int entryCount) {
    }

    public record LastChangeInfo(String formattedDelta, boolean positive, Instant timestamp, boolean hasHistory) {
    }

    public record ActivityTypeCount(
            TransactionType type,
            long count,
            String label,
            int percent,
            String colorVar,
            String badgeClass,
            String dashArray,
            String dashOffset) {
    }

    public static String friendlyAssetLabel(String code) {
        if (code == null || code.isBlank()) {
            return "";
        }
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "GOLD_COINS" -> "Gold Coins";
            case "DIAMONDS" -> "Diamonds";
            case "LOYALTY_POINTS" -> "Loyalty Points";
            default -> {
                String[] parts = code.trim().toLowerCase(Locale.ROOT).split("_+");
                StringBuilder sb = new StringBuilder();
                for (String part : parts) {
                    if (part.isEmpty())
                        continue;
                    if (!sb.isEmpty())
                        sb.append(' ');
                    sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
                }
                yield sb.toString();
            }
        };
    }

    public static String assetIconName(String code) {
        if (code == null)
            return "coin";
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "DIAMONDS" -> "diamond";
            case "LOYALTY_POINTS" -> "star";
            default -> "coin";
        };
    }

    public static String friendlyTypeLabel(TransactionType type, String direction) {
        if (type == null)
            return "Transaction";
        return switch (type) {
            case TOPUP -> "Added credits";
            case BONUS -> "Bonus grant";
            case SPEND -> "Used credits";
            case REVERSAL -> "Reversal";
            case TRANSFER -> {
                if ("RECEIVED".equalsIgnoreCase(direction))
                    yield "Received transfer";
                if ("SENT".equalsIgnoreCase(direction))
                    yield "Sent transfer";
                yield "Transfer";
            }
        };
    }

    public static String friendlyStatusLabel(com.vaultcore.wallet.enums.Status status) {
        if (status == null)
            return "";
        return switch (status) {
            case SUCCESS -> "Completed";
            case FAILED -> "Failed";
        };
    }

    @GetMapping("/")
    public String dashboard(
            @RequestParam(required = false) String viewAs,
            @RequestParam(required = false) String email,
            Authentication authentication,
            HttpServletResponse response,
            Model model) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        boolean admin = isAdminAuth(authentication);
        ReadTargetResolution resolved;
        try {
            resolved = resolveReadTarget(authentication, currentUser, viewAs, email);
        } catch (ResourceNotFoundException ex) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("activeNav", "error");
            return "error/404";
        }
        if (resolved.forbidden()) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("activeNav", "error");
            return "error/403";
        }

        UserResponseDto selectedUser = resolved.targetUser();
        String selectedEmail = selectedUser.email();
        String firstName = "there";
        if (selectedUser.name() != null && !selectedUser.name().isBlank()) {
            firstName = selectedUser.name().trim().split("\\s+")[0];
        }

        List<UserAssetBalanceResponseDto> balances = transactionService.getBalances(selectedEmail);
        List<ListTransactionResponseDto> recentTransactions = transactionService.getTransactionHistory(selectedEmail, 0,
                5);

        Instant now = Instant.now();
        Instant cutoff7d = now.minus(7, ChronoUnit.DAYS);
        Instant cutoff30d = now.minus(30, ChronoUnit.DAYS);

        Map<String, SparklineData> sparklines = new LinkedHashMap<>();
        Map<String, TrendChartData> trendCharts7d = new LinkedHashMap<>();
        Map<String, TrendChartData> trendCharts30d = new LinkedHashMap<>();
        Map<String, LastChangeInfo> lastChanges = new LinkedHashMap<>();

        String defaultTrendAsset = balances.stream()
                .filter(b -> b.balance() > 0)
                .map(UserAssetBalanceResponseDto::assetCode)
                .findFirst()
                .orElse(balances.isEmpty() ? "" : balances.get(0).assetCode());

        for (UserAssetBalanceResponseDto b : balances) {
            List<BalanceHistoryPointDto> history = transactionService.getBalanceHistory(selectedEmail, b.assetCode());
            sparklines.put(b.assetCode(), buildSparkline(b.assetName(), b.balance(), history));

            List<BalanceHistoryPointDto> hist7d = history.stream()
                    .filter(p -> p.createdAt() != null && !p.createdAt().isBefore(cutoff7d))
                    .toList();
            List<BalanceHistoryPointDto> hist30d = history.stream()
                    .filter(p -> p.createdAt() != null && !p.createdAt().isBefore(cutoff30d))
                    .toList();
            long pre7dBase = baseBalanceBeforeCutoff(history, cutoff7d);
            long pre30dBase = baseBalanceBeforeCutoff(history, cutoff30d);
            trendCharts7d.put(b.assetCode(),
                    buildTrendChart(b.assetCode(), friendlyAssetLabel(b.assetCode()), b.balance(), pre7dBase, hist7d));
            trendCharts30d.put(b.assetCode(), buildTrendChart(b.assetCode(), friendlyAssetLabel(b.assetCode()),
                    b.balance(), pre30dBase, hist30d));
            lastChanges.put(b.assetCode(), computeLastChange(history));
        }

        List<ListTransactionResponseDto> allUserRecent = transactionService.getTransactionHistory(selectedEmail, 0, 50);
        Map<TransactionType, Long> counts = new LinkedHashMap<>();
        for (TransactionType t : TransactionType.values()) {
            counts.put(t, 0L);
        }
        for (ListTransactionResponseDto tx : allUserRecent) {
            counts.computeIfPresent(tx.transactionType(), (k, v) -> v + 1);
        }
        long totalActivity = counts.values().stream().mapToLong(Long::longValue).sum();
        double donutCircumference = 2.0 * Math.PI * 46.0;
        double[] cumulativeOffset = { 0.0 };
        List<ActivityTypeCount> activitySummary = counts.entrySet().stream()
                .map(e -> {
                    long c = e.getValue();
                    int pct = totalActivity > 0
                            ? (int) Math.round((c * 100.0) / totalActivity)
                            : 0;
                    double segLen = (totalActivity > 0 && c > 0)
                            ? (c / (double) totalActivity) * donutCircumference
                            : 0.0;
                    String dashArr = String.format(Locale.ROOT, "%.2f %.2f",
                            Math.max(0.0, segLen - (segLen > 4 ? 2.0 : 0.0)), donutCircumference);
                    String dashOff = String.format(Locale.ROOT, "%.2f", -cumulativeOffset[0]);
                    cumulativeOffset[0] += segLen;
                    return new ActivityTypeCount(
                            e.getKey(),
                            c,
                            friendlyTypeLabel(e.getKey(), null),
                            pct,
                            activityColorVar(e.getKey()),
                            activityBadgeClass(e.getKey()),
                            dashArr,
                            dashOff);
                })
                .toList();

        AuditReconciliationResponseDto auditHealth = admin ? transactionService.getReconciliationAudit() : null;

        populateHeaderIdentity(model, authentication, currentUser, selectedUser, resolved.readOnlyView());
        model.addAttribute("firstName", firstName);
        model.addAttribute("balances", balances);
        model.addAttribute("sparklines", sparklines);
        model.addAttribute("trendCharts7d", trendCharts7d);
        model.addAttribute("trendCharts30d", trendCharts30d);
        model.addAttribute("defaultTrendAsset", defaultTrendAsset);
        model.addAttribute("lastChanges", lastChanges);
        model.addAttribute("activitySummary", activitySummary);
        model.addAttribute("totalActivity", totalActivity);
        model.addAttribute("recentTransactions", recentTransactions);
        model.addAttribute("lastActivityAt",
                !recentTransactions.isEmpty() ? recentTransactions.get(0).createdAt() : null);
        model.addAttribute("auditHealth", auditHealth);
        model.addAttribute("canAddCredits", admin || properties.getSecurity().isSelfServiceTopup());
        model.addAttribute("canGrantBonus", admin);
        model.addAttribute("activeNav", "dashboard");
        return "dashboard";
    }

    private static String activityColorVar(TransactionType type) {
        if (type == null)
            return "var(--primary)";
        return switch (type) {
            case TOPUP -> "var(--success)";
            case BONUS -> "var(--primary-2)";
            case SPEND -> "var(--danger)";
            case TRANSFER -> "var(--primary)";
            case REVERSAL -> "var(--accent)";
        };
    }

    private static String activityBadgeClass(TransactionType type) {
        if (type == null)
            return "badge-neutral";
        return switch (type) {
            case TOPUP -> "badge-success";
            case BONUS -> "badge-amber";
            case TRANSFER -> "badge-info";
            case SPEND -> "badge-danger";
            case REVERSAL -> "badge-neutral";
        };
    }

    private long baseBalanceBeforeCutoff(List<BalanceHistoryPointDto> fullHistory, Instant cutoff) {
        long base = 0L;
        for (BalanceHistoryPointDto p : fullHistory) {
            if (p.createdAt() != null && p.createdAt().isBefore(cutoff)) {
                base = p.balanceAfter();
            }
        }
        return base;
    }

    private TrendChartData buildTrendChart(
            String assetCode,
            String assetLabel,
            long currentBalance,
            long startBalance,
            List<BalanceHistoryPointDto> points) {
        if (points == null || points.isEmpty()) {
            return new TrendChartData(
                    assetCode,
                    assetLabel,
                    false,
                    "56,182 536,182",
                    "",
                    Collections.emptyList(),
                    List.of(new YAxisTick("182", String.format(Locale.US, "%,d", currentBalance)),
                            new YAxisTick("101", ""),
                            new YAxisTick("20", "")),
                    currentBalance,
                    currentBalance,
                    currentBalance,
                    "0",
                    true,
                    0);
        }

        List<Long> balances = new java.util.ArrayList<>(points.size() + 1);
        balances.add(startBalance);
        long peak = startBalance;
        long minVal = startBalance;
        for (BalanceHistoryPointDto p : points) {
            balances.add(p.balanceAfter());
            peak = Math.max(peak, p.balanceAfter());
            minVal = Math.min(minVal, p.balanceAfter());
        }

        long yMin = Math.min(0L, minVal);
        long rawTop = Math.max(10L, Math.max(peak, currentBalance));
        long yMax = niceAxisMax(rawTop);
        double range = Math.max(1.0, (double) (yMax - yMin));

        double left = 56.0;
        double right = 536.0;
        double top = 20.0;
        double bottom = 182.0;
        double width = right - left;
        double height = bottom - top;

        int totalNodes = balances.size();
        List<TrendChartPoint> chartPoints = new java.util.ArrayList<>(totalNodes);
        StringBuilder lineSb = new StringBuilder();
        StringBuilder areaSb = new StringBuilder();

        for (int i = 0; i < totalNodes; i++) {
            double x = left + (width * i) / (totalNodes - 1);
            double norm = (balances.get(i) - yMin) / range;
            double y = bottom - (norm * height);
            String xs = String.format(Locale.ROOT, "%.1f", x);
            String ys = String.format(Locale.ROOT, "%.1f", y);
            if (i > 0) {
                lineSb.append(' ');
                areaSb.append(' ');
            }
            lineSb.append(xs).append(',').append(ys);
            areaSb.append(xs).append(',').append(ys);

            boolean isOrigin = (i == 0);
            long bal = balances.get(i);
            long delta = isOrigin ? 0L : (bal - balances.get(i - 1));
            String sign = delta > 0 ? "+" : "";
            String deltaStr = isOrigin ? "Start" : sign + String.format(Locale.US, "%,d", delta);
            String typeLabel = isOrigin ? "Opening balance"
                    : friendlyTypeLabel(points.get(i - 1).transactionType(), delta < 0 ? "SENT" : "RECEIVED");
            String iso = isOrigin ? "" : points.get(i - 1).createdAt().toString();

            chartPoints.add(new TrendChartPoint(
                    xs, ys, bal, delta,
                    String.format(Locale.US, "%,d", bal),
                    deltaStr,
                    typeLabel,
                    iso,
                    isOrigin));
        }

        areaSb.append(' ').append(String.format(Locale.ROOT, "%.1f,%.1f", right, bottom))
                .append(' ').append(String.format(Locale.ROOT, "%.1f,%.1f", left, bottom));

        List<YAxisTick> yTicks = new java.util.ArrayList<>(4);
        for (int k = 0; k <= 3; k++) {
            double frac = k / 3.0;
            double yVal = bottom - frac * height;
            long v = Math.round(yMin + frac * (yMax - yMin));
            yTicks.add(new YAxisTick(String.format(Locale.ROOT, "%.1f", yVal), String.format(Locale.US, "%,d", v)));
        }

        long net = currentBalance - startBalance;
        String netText = (net > 0 ? "+" : "") + String.format(Locale.US, "%,d", net);

        return new TrendChartData(
                assetCode,
                assetLabel,
                true,
                lineSb.toString(),
                areaSb.toString(),
                chartPoints,
                yTicks,
                startBalance,
                peak,
                currentBalance,
                netText,
                net >= 0,
                points.size());
    }

    private static long niceAxisMax(long rawMax) {
        if (rawMax <= 10)
            return 12;
        double magnitude = Math.pow(10, Math.floor(Math.log10(rawMax)));
        double scaled = rawMax / magnitude;
        double nice;
        if (scaled <= 1.2)
            nice = 1.2;
        else if (scaled <= 1.5)
            nice = 1.5;
        else if (scaled <= 2.0)
            nice = 2.0;
        else if (scaled <= 3.0)
            nice = 3.0;
        else if (scaled <= 5.0)
            nice = 5.0;
        else if (scaled <= 6.0)
            nice = 6.0;
        else if (scaled <= 8.0)
            nice = 8.0;
        else
            nice = 10.0;
        return Math.max(rawMax, Math.round(nice * magnitude));
    }

    private LastChangeInfo computeLastChange(List<BalanceHistoryPointDto> history) {
        if (history == null || history.isEmpty()) {
            return new LastChangeInfo("No activity yet", true, null, false);
        }
        BalanceHistoryPointDto last = history.get(history.size() - 1);
        long prevBalance = history.size() >= 2 ? history.get(history.size() - 2).balanceAfter() : 0L;
        long delta = last.balanceAfter() - prevBalance;
        boolean positive = delta >= 0;
        String sign = delta > 0 ? "+" : "";
        return new LastChangeInfo(sign + String.format(Locale.US, "%,d", delta), positive, last.createdAt(), true);
    }

    private SparklineData buildSparkline(String assetName, long currentBalance, List<BalanceHistoryPointDto> points) {
        if (points == null || points.isEmpty()) {
            return new SparklineData("4,28 176,28", "", false, "176.0", "28.0", 0,
                    assetName + " balance steady at " + currentBalance);
        }
        if (points.size() == 1) {
            long val = points.get(0).balanceAfter();
            return new SparklineData(
                    "4,30 176,8",
                    "4,32 4,30 176,8 176,32",
                    true,
                    "176.0",
                    "8.0",
                    1,
                    assetName + " balance history: 1 entry, latest " + val);
        }
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (BalanceHistoryPointDto p : points) {
            min = Math.min(min, p.balanceAfter());
            max = Math.max(max, p.balanceAfter());
        }
        long yFloor = Math.min(0L, min);
        long yCeil = Math.max(max, Math.round(max * 1.08));
        double range = Math.max(1.0, (double) (yCeil - yFloor));

        List<Long> plotted = new java.util.ArrayList<>(points.size() + 1);
        if (points.get(0).balanceAfter() > 0) {
            plotted.add(0L);
        }
        for (BalanceHistoryPointDto p : points) {
            plotted.add(p.balanceAfter());
        }

        StringBuilder sb = new StringBuilder();
        StringBuilder areaSb = new StringBuilder();
        int n = plotted.size();
        String lastX = "176.0";
        String lastY = "18.0";
        for (int i = 0; i < n; i++) {
            double x = 4.0 + (172.0 * i) / (n - 1);
            double norm = (plotted.get(i) - yFloor) / range;
            double y = 30.0 - (norm * 24.0);
            String xs = String.format(Locale.ROOT, "%.1f", x);
            String ys = String.format(Locale.ROOT, "%.1f", y);
            if (i > 0) {
                sb.append(' ');
                areaSb.append(' ');
            }
            sb.append(xs).append(',').append(ys);
            areaSb.append(xs).append(',').append(ys);
            lastX = xs;
            lastY = ys;
        }
        areaSb.append(" 176.0,32.0 4.0,32.0");

        String summary = String.format("%s balance trend over %d entries: min %d, max %d, latest %d",
                assetName, points.size(), min, max, currentBalance);
        return new SparklineData(sb.toString(), areaSb.toString(), true, lastX, lastY, points.size(), summary);
    }

    @GetMapping("/transactions/new")
    public String newTransaction(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) String type,
            Authentication authentication,
            HttpServletResponse response,
            Model model) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        boolean admin = isAdminAuth(authentication);

        if (currentUser == null || (!admin && email != null && !email.isBlank()
                && !email.trim().equalsIgnoreCase(currentUser.email()))) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("activeNav", "error");
            return "error/403";
        }

        UserResponseDto targetUser = currentUser;
        if (admin && email != null && !email.isBlank() && !email.trim().equalsIgnoreCase(currentUser.email())) {
            User found = userRepository.findByEmailIgnoreCase(email.trim()).orElse(null);
            if (found != null) {
                targetUser = userAuthService.toDto(found);
            }
        }

        String selectedEmail = targetUser.email();
        List<AssetResponseDto> assets = transactionService.getAllAssets();
        List<UserAssetBalanceResponseDto> balances = transactionService.getBalances(selectedEmail);
        Map<String, Long> balanceMap = new LinkedHashMap<>();
        for (UserAssetBalanceResponseDto b : balances) {
            balanceMap.put(b.assetCode(), b.balance());
        }
        String defaultAssetCode = balances.stream()
                .filter(b -> b.balance() > 0)
                .map(UserAssetBalanceResponseDto::assetCode)
                .findFirst()
                .orElse(assets.isEmpty() ? "" : assets.get(0).code());

        boolean canAddCredits = admin || properties.getSecurity().isSelfServiceTopup();
        boolean canGrantBonus = admin;

        String presetType = canAddCredits ? "TOPUP" : "SPEND";
        if (type != null && !type.isBlank()) {
            String norm = type.trim().toUpperCase(Locale.ROOT);
            if (("TOPUP".equals(norm) && canAddCredits)
                    || ("BONUS".equals(norm) && canGrantBonus)
                    || "SPEND".equals(norm)
                    || "TRANSFER".equals(norm)) {
                presetType = norm;
            }
        }

        populateHeaderIdentity(model, authentication, currentUser, targetUser, false);
        model.addAttribute("canAddCredits", canAddCredits);
        model.addAttribute("canGrantBonus", canGrantBonus);
        model.addAttribute("isAdminActing", admin);
        model.addAttribute("assets", assets);
        model.addAttribute("balances", balances);
        model.addAttribute("balanceMap", balanceMap);
        model.addAttribute("defaultAssetCode", defaultAssetCode);
        model.addAttribute("presetType", presetType);
        model.addAttribute("transactionTypes", TransactionType.values());
        model.addAttribute("activeNav", "new-transaction");
        return "transaction-new";
    }

    @GetMapping("/history")
    public String history(
            @RequestParam(required = false) String viewAs,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) String assetCode,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "10") int size,
            Authentication authentication,
            HttpServletResponse response,
            Model model) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        ReadTargetResolution resolved;
        try {
            resolved = resolveReadTarget(authentication, currentUser, viewAs, email);
        } catch (ResourceNotFoundException ex) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("activeNav", "error");
            return "error/404";
        }
        if (resolved.forbidden()) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("activeNav", "error");
            return "error/403";
        }

        UserResponseDto selectedUser = resolved.targetUser();
        String selectedEmail = selectedUser.email();
        List<AssetResponseDto> assets = transactionService.getAllAssets();

        int sanitizedPage = Math.max(0, page);
        int sanitizedSize = Math.min(100, Math.max(1, size));

        Instant fromInstant = null;
        Instant toInstant = null;
        String filterError = null;
        try {
            fromInstant = transactionService.parseFromDate(from);
            toInstant = transactionService.parseToDate(to);
            if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
                filterError = "'From' date must not be after 'To' date.";
                fromInstant = null;
                toInstant = null;
            }
        } catch (IllegalArgumentException ex) {
            filterError = ex.getMessage();
        }

        String normalizedAsset = (assetCode != null && !assetCode.isBlank()) ? assetCode.trim() : null;

        List<ListTransactionResponseDto> transactions;
        long totalCount = 0;
        int totalPages = 0;

        if (filterError == null) {
            totalCount = transactionService.countTransactions(selectedEmail, type, normalizedAsset, fromInstant,
                    toInstant);
            transactions = transactionService.getTransactionHistory(
                    selectedEmail, type, normalizedAsset, fromInstant, toInstant, sanitizedPage, sanitizedSize, true);
            totalPages = (int) Math.ceil((double) totalCount / sanitizedSize);
        } else {
            transactions = Collections.emptyList();
        }

        long displayStart = totalCount > 0 ? (long) sanitizedPage * sanitizedSize + 1 : 0;
        long displayEnd = Math.min((long) (sanitizedPage + 1) * sanitizedSize, totalCount);

        populateHeaderIdentity(model, authentication, currentUser, selectedUser, resolved.readOnlyView());
        model.addAttribute("assets", assets);
        model.addAttribute("transactionTypes", TransactionType.values());
        model.addAttribute("filterType", type != null ? type.name() : "");
        model.addAttribute("filterAssetCode", normalizedAsset != null ? normalizedAsset : "");
        model.addAttribute("filterFrom", from != null ? from.trim() : "");
        model.addAttribute("filterTo", to != null ? to.trim() : "");
        model.addAttribute("filterError", filterError);
        model.addAttribute("transactions", transactions);
        model.addAttribute("currentPage", sanitizedPage);
        model.addAttribute("pageSize", sanitizedSize);
        model.addAttribute("totalCount", totalCount);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("displayStart", displayStart);
        model.addAttribute("displayEnd", displayEnd);
        model.addAttribute("hasPrev", sanitizedPage > 0);
        model.addAttribute("hasNext", sanitizedPage + 1 < totalPages);
        model.addAttribute("activeNav", "history");
        return "history";
    }

    @GetMapping("/transactions/{id}")
    public String transactionDetail(
            @PathVariable UUID id,
            @RequestParam(required = false) String viewAs,
            @RequestParam(required = false) String email,
            Authentication authentication,
            Model model,
            HttpServletResponse response) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        boolean admin = isAdminAuth(authentication);
        ReadTargetResolution resolved;
        try {
            resolved = resolveReadTarget(authentication, currentUser, viewAs, email);
        } catch (ResourceNotFoundException ex) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("activeNav", "error");
            return "error/404";
        }
        if (resolved.forbidden()) {
            populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("activeNav", "error");
            return "error/403";
        }

        populateHeaderIdentity(model, authentication, currentUser, resolved.targetUser(), resolved.readOnlyView());

        if (!admin && !transactionService.isUserPartyToTransaction(id, currentUser.email())) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("activeNav", "error");
            return "error/404";
        }

        try {
            TransactionDetailResponseDto detail = transactionService.getTransactionDetail(id);
            model.addAttribute("detail", detail);
            model.addAttribute("activeNav", "history");
            return "transaction-detail";
        } catch (ResourceNotFoundException ex) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("activeNav", "error");
            return "error/404";
        }
    }

    @GetMapping("/audit")
    public String audit(Authentication authentication, Model model) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        AuditReconciliationResponseDto audit = transactionService.getReconciliationAudit();
        populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
        model.addAttribute("audit", audit);
        model.addAttribute("activeNav", "audit");
        return "audit";
    }

    @GetMapping("/admin")
    public String admin(Authentication authentication, Model model) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        List<AssetResponseDto> assets = transactionService.getAllAssets();
        populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
        model.addAttribute("assets", assets);
        model.addAttribute("activeNav", "admin");
        return "admin";
    }

    @GetMapping("/ui-kit")
    public String uiKit(Authentication authentication, Model model, HttpServletResponse response) {
        UserResponseDto currentUser = resolveCurrentUser(authentication);
        populateHeaderIdentity(model, authentication, currentUser, currentUser, false);
        if (!uiKitEnabled) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("activeNav", "error");
            return "error/404";
        }
        model.addAttribute("activeNav", "ui-kit");
        return "ui-kit";
    }
}
