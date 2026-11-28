/* VaultCore UI v2 - Modular Vanilla Client Runtime (Zero Dependencies, Offline-Ready) */
(function () {
  "use strict";

  /* ---------------- Utilities & Security ---------------- */
  function escapeHtml(text) {
    if (text === null || text === undefined) return "";
    return String(text)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function prefersReducedMotion() {
    return window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  }

  function isTouchDevice() {
    return window.matchMedia && window.matchMedia("(pointer: coarse)").matches;
  }

  function initVisibilityPause() {
    function sync() {
      document.body.classList.toggle("vc-tab-hidden", document.hidden === true);
    }
    document.addEventListener("visibilitychange", sync);
    sync();
  }

  function csrfHeaders() {
    var tokenMeta = document.querySelector('meta[name="_csrf"]');
    var headerMeta = document.querySelector('meta[name="_csrf_header"]');
    var headers = {};
    if (tokenMeta && headerMeta) {
      headers[headerMeta.getAttribute("content")] = tokenMeta.getAttribute("content");
    }
    return headers;
  }

  function generateUuidV4() {
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      return window.crypto.randomUUID();
    }
    return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, function (c) {
      var r = (Math.random() * 16) | 0;
      var v = c === "x" ? r : (r & 0x3) | 0x8;
      return v.toString(16);
    });
  }

  function formatNumber(n) {
    if (n === null || n === undefined || isNaN(Number(n))) return "0";
    return Number(n).toLocaleString();
  }

  function formatRelativeTime(isoStr) {
    if (!isoStr) return "";
    var date = new Date(isoStr);
    if (isNaN(date.getTime())) return isoStr;
    var diffSec = Math.round((date.getTime() - Date.now()) / 1000);
    var abs = Math.abs(diffSec);
    if (abs < 45) return diffSec <= 0 ? "Just now" : "In seconds";
    if (abs < 3600) {
      var m = Math.round(abs / 60);
      return m + "m " + (diffSec <= 0 ? "ago" : "from now");
    }
    if (abs < 86400) {
      var h = Math.round(abs / 3600);
      return h + "h " + (diffSec <= 0 ? "ago" : "from now");
    }
    var d = Math.round(abs / 86400);
    if (d < 14) return d + "d ago";
    return date.toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
  }

  function friendlyAssetLabel(code) {
    if (!code) return "";
    if (code === "GOLD_COINS") return "Gold Coins";
    if (code === "DIAMONDS") return "Diamonds";
    if (code === "LOYALTY_POINTS") return "Loyalty Points";
    return code
      .toLowerCase()
      .split("_")
      .map(function (w) { return w ? w.charAt(0).toUpperCase() + w.slice(1) : ""; })
      .join(" ");
  }

  function friendlyTypeLabel(type, direction) {
    if (type === "TOPUP") return "Added credits";
    if (type === "BONUS") return "Bonus grant";
    if (type === "SPEND") return "Used credits";
    if (type === "REVERSAL") return "Reversal";
    if (type === "TRANSFER") {
      if (direction === "RECEIVED") return "Received transfer";
      if (direction === "SENT") return "Sent transfer";
      return "Transfer";
    }
    return type || "Transaction";
  }

  function friendlyStatusLabel(status) {
    if (status === "SUCCESS") return "Completed";
    if (status === "FAILED") return "Failed";
    if (status === "PENDING") return "In progress";
    return status || "";
  }

  /* ---------------- Toasts ---------------- */
  function showToast(message, variant) {
    var stack = document.getElementById("toastStack");
    if (!stack) return;
    var kind = variant === "danger" ? "is-danger" : variant === "success" ? "is-success" : "is-info";
    var toast = document.createElement("div");
    toast.className = "vc-toast " + kind;
    toast.setAttribute("role", "status");
    toast.innerHTML =
      '<div style="flex:1;">' + escapeHtml(message) + "</div>" +
      '<button type="button" class="btn btn-ghost btn-sm" aria-label="Dismiss notification" style="min-height:24px;padding:0 6px;">Close</button>';
    var dismissBtn = toast.querySelector("button");
    dismissBtn.addEventListener("click", function () { toast.remove(); });
    stack.appendChild(toast);
    window.setTimeout(function () {
      if (toast.parentNode) toast.remove();
    }, 4200);
  }

  /* ---------------- Accessible Modal Manager (Focus Trap + ESC) ---------------- */
  var activeModalTrigger = null;

  function getFocusable(container) {
    return Array.prototype.slice.call(
      container.querySelectorAll('a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])')
    ).filter(function (el) {
      return el.offsetParent !== null || el === document.activeElement;
    });
  }

  function openModal(modalId) {
    var modal = document.getElementById(modalId);
    if (!modal) return;
    activeModalTrigger = document.activeElement;
    modal.classList.remove("vc-hidden");
    var focusables = getFocusable(modal);
    if (focusables.length > 0) {
      window.setTimeout(function () { focusables[0].focus(); }, 10);
    }
  }

  function closeModal(modalId) {
    var modal = document.getElementById(modalId);
    if (!modal || modal.classList.contains("vc-hidden")) return;
    modal.classList.add("vc-hidden");
    if (activeModalTrigger && typeof activeModalTrigger.focus === "function") {
      activeModalTrigger.focus();
      activeModalTrigger = null;
    }
  }

  function initModals() {
    document.addEventListener("click", function (e) {
      var closeTarget = e.target.closest("[data-close-modal]");
      if (closeTarget) {
        closeModal(closeTarget.getAttribute("data-close-modal"));
        return;
      }
      if (e.target.classList && e.target.classList.contains("vc-modal-backdrop") && e.target.id) {
        closeModal(e.target.id);
      }
    });

    document.addEventListener("keydown", function (e) {
      var openBackdrop = document.querySelector(".vc-modal-backdrop:not(.vc-hidden)");
      if (!openBackdrop) return;
      if (e.key === "Escape") {
        e.preventDefault();
        closeModal(openBackdrop.id);
        return;
      }
      if (e.key === "Tab") {
        var focusables = getFocusable(openBackdrop);
        if (focusables.length === 0) return;
        var first = focusables[0];
        var last = focusables[focusables.length - 1];
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    });
  }

  /* ---------------- Cursor Specular Glass Glow, Optical Micro-Tilt & Living Aura ---------------- */
  function initCursorGlow() {
    if (prefersReducedMotion() || isTouchDevice()) return;
    var aura = document.getElementById("vcCursorAura");
    var targetX = window.innerWidth * 0.55;
    var targetY = window.innerHeight * 0.30;
    var curX = targetX;
    var curY = targetY;
    var auraLoopRunning = false;

    function tickAura() {
      if (!aura || document.hidden) {
        auraLoopRunning = false;
        return;
      }
      curX += (targetX - curX) * 0.08;
      curY += (targetY - curY) * 0.08;
      aura.style.setProperty("--aura-x", curX.toFixed(1) + "px");
      aura.style.setProperty("--aura-y", curY.toFixed(1) + "px");
      if (Math.abs(targetX - curX) > 0.4 || Math.abs(targetY - curY) > 0.4) {
        window.requestAnimationFrame(tickAura);
      } else {
        auraLoopRunning = false;
      }
    }

    var pendingCard = null;
    document.addEventListener("mousemove", function (e) {
      targetX = e.clientX;
      targetY = e.clientY;
      if (aura && !auraLoopRunning) {
        auraLoopRunning = true;
        window.requestAnimationFrame(tickAura);
      }
      var target = e.target.closest("[data-cursor-glow]");
      if (!target || pendingCard) return;
      pendingCard = window.requestAnimationFrame(function () {
        pendingCard = null;
        var rect = target.getBoundingClientRect();
        var px = e.clientX - rect.left;
        var py = e.clientY - rect.top;
        target.style.setProperty("--mx", Math.round(px) + "px");
        target.style.setProperty("--my", Math.round(py) + "px");
        var rx = ((0.5 - py / Math.max(1, rect.height)) * 2.4).toFixed(2);
        var ry = ((px / Math.max(1, rect.width) - 0.5) * 2.4).toFixed(2);
        target.style.setProperty("--rx", rx + "deg");
        target.style.setProperty("--ry", ry + "deg");
      });
    }, { passive: true });

    document.addEventListener("mouseout", function (e) {
      var target = e.target.closest("[data-cursor-glow]");
      if (target && !target.contains(e.relatedTarget)) {
        target.style.setProperty("--rx", "0deg");
        target.style.setProperty("--ry", "0deg");
      }
    }, { passive: true });
  }

  /* ---------------- Relative Timestamps + Localized Tooltip ---------------- */
  function initTimestamps() {
    document.querySelectorAll(".local-time").forEach(function (el) {
      var iso = el.getAttribute("data-utc") || el.getAttribute("datetime") || el.textContent.trim();
      if (!iso) return;
      var d = new Date(iso);
      if (isNaN(d.getTime())) return;
      var fullStr = d.toLocaleString(undefined, {
        year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit"
      });
      el.setAttribute("title", fullStr);
      if (el.getAttribute("data-format") === "relative") {
        el.textContent = formatRelativeTime(iso);
      } else {
        el.textContent = fullStr;
      }
    });
  }

  /* ---------------- Count-Up Balance Reveal ---------------- */
  function initCountUp() {
    var nodes = document.querySelectorAll("[data-count-up]");
    if (!nodes.length || prefersReducedMotion()) return;
    nodes.forEach(function (node) {
      var target = Number(node.getAttribute("data-count-up"));
      if (isNaN(target)) return;
      var start = performance.now();
      var dur = 380;
      function frame(now) {
        var progress = Math.min(1, (now - start) / dur);
        var eased = 1 - Math.pow(1 - progress, 3);
        node.textContent = Math.round(target * eased).toLocaleString();
        if (progress < 1) {
          window.requestAnimationFrame(frame);
        } else {
          node.textContent = target.toLocaleString();
        }
      }
      window.requestAnimationFrame(frame);
    });
  }

  /* ---------------- Copy Buttons ---------------- */
  function initCopyButtons() {
    document.addEventListener("click", function (e) {
      var btn = e.target.closest("[data-copy-value]");
      if (!btn) return;
      var val = btn.getAttribute("data-copy-value");
      if (!val) return;
      var labelSpan = btn.querySelector("[data-copy-label]");
      var origLabel = labelSpan ? labelSpan.textContent : null;
      var finish = function () {
        btn.classList.add("is-copied");
        if (labelSpan) labelSpan.textContent = "Copied";
        showToast("Copied to clipboard", "success");
        window.setTimeout(function () {
          btn.classList.remove("is-copied");
          if (labelSpan && origLabel) labelSpan.textContent = origLabel;
        }, 1600);
      };
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(val).then(finish).catch(function () {
          showToast("Copy unavailable in this browser", "info");
        });
      } else {
        var ta = document.createElement("textarea");
        ta.value = val;
        ta.style.position = "fixed";
        ta.style.left = "-9999px";
        document.body.appendChild(ta);
        ta.select();
        try { document.execCommand("copy"); finish(); } catch (err) { showToast("Copy failed", "danger"); }
        document.body.removeChild(ta);
      }
    });
  }

  /* ---------------- Admin View-As Switcher & Session Account Menu ---------------- */
  function navigateWithViewAs(email) {
    var url = new URL(window.location.href);
    url.searchParams.delete("email");
    url.searchParams.delete("page");
    var ownEmail = document.body.getAttribute("data-own-email") || "";
    if (!email || (ownEmail && email.toLowerCase() === ownEmail.toLowerCase())) {
      url.searchParams.delete("viewAs");
    } else {
      url.searchParams.set("viewAs", email);
    }
    window.location.href = url.toString();
  }

  function initUserSwitcher() {
    var selector = document.getElementById("userSelector");
    if (!selector) return;

    selector.addEventListener("change", function () {
      navigateWithViewAs(selector.value);
    });

    var trigger = document.getElementById("userSwitcherBtn");
    var menu = document.getElementById("userSwitcherMenu");
    var search = document.getElementById("userSwitcherSearch");
    var list = document.getElementById("userSwitcherList");
    if (!trigger || !menu) return;

    function toggleMenu(open) {
      var shouldOpen = typeof open === "boolean" ? open : menu.classList.contains("vc-hidden");
      menu.classList.toggle("vc-hidden", !shouldOpen);
      trigger.setAttribute("aria-expanded", String(shouldOpen));
      if (shouldOpen && search) {
        search.value = "";
        filterOptions("");
        window.setTimeout(function () { search.focus(); }, 10);
      }
    }

    function filterOptions(q) {
      if (!list) return;
      var term = (q || "").trim().toLowerCase();
      list.querySelectorAll(".vc-combobox-option").forEach(function (opt) {
        var name = (opt.getAttribute("data-user-name") || "").toLowerCase();
        var email = (opt.getAttribute("data-user-email") || "").toLowerCase();
        var visible = !term || name.indexOf(term) !== -1 || email.indexOf(term) !== -1;
        opt.parentElement.style.display = visible ? "" : "none";
      });
    }

    trigger.addEventListener("click", function (e) {
      e.stopPropagation();
      toggleMenu();
    });

    if (search) {
      search.addEventListener("input", function () { filterOptions(search.value); });
      search.addEventListener("keydown", function (e) {
        if (e.key === "Escape") { toggleMenu(false); trigger.focus(); }
      });
    }

    if (list) {
      list.addEventListener("click", function (e) {
        var btn = e.target.closest("[data-user-email]");
        if (!btn) return;
        toggleMenu(false);
        navigateWithViewAs(btn.getAttribute("data-user-email"));
      });
    }

    document.addEventListener("click", function (e) {
      if (!menu.classList.contains("vc-hidden") && !e.target.closest(".vc-combobox")) {
        toggleMenu(false);
      }
    });
  }

  function initAccountMenu() {
    var btn = document.getElementById("accountMenuBtn");
    var pop = document.getElementById("accountMenuPopover");
    if (!btn || !pop) return;

    function setOpen(open) {
      pop.classList.toggle("vc-hidden", !open);
      btn.setAttribute("aria-expanded", String(open));
    }

    btn.addEventListener("click", function (e) {
      e.stopPropagation();
      setOpen(pop.classList.contains("vc-hidden"));
    });

    document.addEventListener("click", function (e) {
      if (!pop.classList.contains("vc-hidden") && !pop.contains(e.target) && e.target !== btn) {
        setOpen(false);
      }
    });

    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && !pop.classList.contains("vc-hidden")) {
        setOpen(false);
        btn.focus();
      }
    });
  }

  /* ---------------- Light Palette Switcher (Aurora / Mint / Sunrise / Ocean) ---------------- */
  var PALETTE_LABELS = {
    aurora: "Aurora",
    mint: "Mint",
    sunrise: "Sunrise",
    ocean: "Ocean"
  };

  function applyPalette(name, persistAndNotify) {
    var p = PALETTE_LABELS[name] ? name : "aurora";
    document.documentElement.setAttribute("data-palette", p);
    if (persistAndNotify) {
      try { localStorage.setItem("vc_ui_palette", p); } catch (e) {}
      showToast("Switched palette to " + PALETTE_LABELS[p], "info");
    }
    var activeLabel = document.getElementById("paletteActiveLabel");
    var activeSwatch = document.getElementById("paletteActiveSwatch");
    if (activeLabel) activeLabel.textContent = PALETTE_LABELS[p];
    if (activeSwatch) {
      activeSwatch.className = "palette-swatch-dot palette-swatch-" + p;
    }
    document.querySelectorAll("[data-set-palette]").forEach(function (btn) {
      var match = btn.getAttribute("data-set-palette") === p;
      btn.classList.toggle("is-active", match);
      if (btn.hasAttribute("aria-checked")) btn.setAttribute("aria-checked", String(match));
      var chk = btn.querySelector("[data-palette-check]");
      if (chk) chk.textContent = match ? "Active" : "";
    });
  }

  function initPaletteSwitcher() {
    var current = document.documentElement.getAttribute("data-palette") || "aurora";
    applyPalette(current, false);

    var trigger = document.getElementById("paletteSwitcherBtn");
    var menu = document.getElementById("paletteSwitcherMenu");

    function setOpen(open) {
      if (!menu || !trigger) return;
      menu.classList.toggle("vc-hidden", !open);
      trigger.setAttribute("aria-expanded", String(open));
    }

    if (trigger && menu) {
      trigger.addEventListener("click", function (e) {
        e.stopPropagation();
        setOpen(menu.classList.contains("vc-hidden"));
      });
      document.addEventListener("click", function (e) {
        if (!menu.classList.contains("vc-hidden") && !menu.contains(e.target) && !trigger.contains(e.target)) {
          setOpen(false);
        }
      });
      document.addEventListener("keydown", function (e) {
        if (e.key === "Escape" && !menu.classList.contains("vc-hidden")) {
          setOpen(false);
          trigger.focus();
        }
      });
    }

    document.addEventListener("click", function (e) {
      var btn = e.target.closest("[data-set-palette]");
      if (!btn) return;
      var targetPalette = btn.getAttribute("data-set-palette");
      applyPalette(targetPalette, true);
      setOpen(false);
      closeModal("mobileMoreModal");
    });
  }

  /* ---------------- Glossary Popover, Offline Banner, Onboarding Tour ---------------- */
  function initGlossary() {
    var btn = document.getElementById("glossaryToggleBtn");
    var pop = document.getElementById("glossaryPopover");
    var closeBtn = document.getElementById("glossaryCloseBtn");
    if (!btn || !pop) return;

    function setOpen(open) {
      pop.classList.toggle("vc-hidden", !open);
      btn.setAttribute("aria-expanded", String(open));
    }
    btn.addEventListener("click", function (e) {
      e.stopPropagation();
      setOpen(pop.classList.contains("vc-hidden"));
    });
    if (closeBtn) closeBtn.addEventListener("click", function () { setOpen(false); btn.focus(); });
    document.addEventListener("click", function (e) {
      if (!pop.classList.contains("vc-hidden") && !pop.contains(e.target) && e.target !== btn) {
        setOpen(false);
      }
    });
    var shortcutsLink = document.getElementById("openShortcutsFromGlossary");
    if (shortcutsLink) {
      shortcutsLink.addEventListener("click", function () {
        setOpen(false);
        openModal("shortcutsModal");
      });
    }
  }

  function initOfflineBanner() {
    var banner = document.getElementById("offlineBanner");
    var retryBtn = document.getElementById("offlineRetryBtn");
    if (!banner) return;
    function sync() { banner.classList.toggle("vc-hidden", navigator.onLine !== false); }
    window.addEventListener("online", sync);
    window.addEventListener("offline", sync);
    sync();
    if (retryBtn) {
      retryBtn.addEventListener("click", function () {
        fetch("/actuator/health").then(function (r) {
          if (r.ok) {
            banner.classList.add("vc-hidden");
            showToast("Connection restored", "success");
          } else {
            showToast("Still unable to reach server", "danger");
          }
        }).catch(function () {
          showToast("Still offline", "danger");
        });
      });
    }
  }

  function initOnboardingTour() {
    var tour = document.getElementById("onboardingTour");
    if (!tour) return;
    var TOUR_KEY = "vc_tour_dismissed_v3";
    var isAdmin = document.body.getAttribute("data-is-admin") === "true";
    var steps = [
      {
        title: "Your personal wallet overview",
        body: "Track real-time balances, interactive trend charts, and recent activity across your assets."
      },
      {
        title: "Move credits with live previews",
        body: "Open New Transaction to spend or transfer credits with live before-and-after balance calculations."
      },
      {
        title: isAdmin ? "Audit & administer VaultCore" : "Verify every ledger entry",
        body: isAdmin
          ? "Visit Audit for zero-sum reconciliation or Admin Setup to manage users, assets, and passwords."
          : "Click any transaction to inspect its balanced double-entry debit and credit legs."
      }
    ];
    var stepIdx = 0;
    var badge = document.getElementById("tourStepBadge");
    var titleEl = document.getElementById("tourTitle");
    var bodyEl = document.getElementById("tourBody");
    var nextBtn = document.getElementById("tourNextBtn");
    var dismissBtn = document.getElementById("tourDismissBtn");

    function renderStep() {
      if (badge) badge.textContent = "Step " + (stepIdx + 1) + " of " + steps.length;
      if (titleEl) titleEl.textContent = steps[stepIdx].title;
      if (bodyEl) bodyEl.textContent = steps[stepIdx].body;
      if (nextBtn) nextBtn.textContent = stepIdx === steps.length - 1 ? "Finish tour" : "Next tip";
    }

    function showTour() {
      stepIdx = 0;
      renderStep();
      tour.classList.remove("vc-hidden");
    }

    function hideTour() {
      tour.classList.add("vc-hidden");
      try { localStorage.setItem(TOUR_KEY, "1"); } catch (e) {}
    }

    try {
      if (!localStorage.getItem(TOUR_KEY)) showTour();
    } catch (e) {}

    if (nextBtn) {
      nextBtn.addEventListener("click", function () {
        if (stepIdx < steps.length - 1) {
          stepIdx += 1;
          renderStep();
        } else {
          hideTour();
        }
      });
    }
    if (dismissBtn) dismissBtn.addEventListener("click", hideTour);

    ["restartTourBtn", "mobileRestartTour"].forEach(function (id) {
      var el = document.getElementById(id);
      if (el) el.addEventListener("click", function () {
        try { localStorage.removeItem(TOUR_KEY); } catch (e) {}
        closeModal("mobileMoreModal");
        var pop = document.getElementById("glossaryPopover");
        if (pop) pop.classList.add("vc-hidden");
        showTour();
      });
    });
  }

  /* ---------------- Command Palette & Global Keyboard Shortcuts ---------------- */
  function initCommandPaletteAndShortcuts() {
    if (document.body.getAttribute("data-is-authenticated") !== "true") return;
    var cmdkTrigger = document.getElementById("cmdkTrigger");
    var cmdkInput = document.getElementById("cmdkInput");
    var cmdkList = document.getElementById("cmdkList");
    var isAdmin = document.body.getAttribute("data-is-admin") === "true";
    var viewAs = document.body.getAttribute("data-view-as") || "";
    var viewAsQuery = viewAs ? "?viewAs=" + encodeURIComponent(viewAs) : "";

    function buildCommands() {
      var items = [
        { label: "Dashboard", hint: "Overview & insights", kbd: "g d", url: "/" + viewAsQuery },
        { label: "New Transaction — Transfer", hint: "Send credits to another member", kbd: "n", url: "/transactions/new?type=TRANSFER" },
        { label: "New Transaction — Use credits", hint: "Debit credits from your wallet", kbd: "", url: "/transactions/new?type=SPEND" },
        { label: "Transaction History", hint: "Filter & export records", kbd: "g h", url: "/history" + viewAsQuery },
        { label: "Change Password", hint: "Update your sign-in credentials", kbd: "", url: "/account/password" }
      ];
      if (isAdmin) {
        items.push(
          { label: "New Transaction — Add credits", hint: "Admin top up", kbd: "", url: "/transactions/new?type=TOPUP" },
          { label: "Audit", hint: "Double-entry reconciliation check", kbd: "g a", url: "/audit" },
          { label: "Admin Setup", hint: "Manage users, passwords, assets & wallets", kbd: "", url: "/admin" }
        );
      }
      items.push(
        { label: "Switch palette: Aurora", hint: "Violet, coral & aqua glass", kbd: "", action: function () { applyPalette("aurora", true); } },
        { label: "Switch palette: Mint", hint: "Emerald, teal & gold glass", kbd: "", action: function () { applyPalette("mint", true); } },
        { label: "Switch palette: Sunrise", hint: "Apricot, coral & rose glass", kbd: "", action: function () { applyPalette("sunrise", true); } },
        { label: "Switch palette: Ocean", hint: "Azure, cyan & coral glass", kbd: "", action: function () { applyPalette("ocean", true); } },
        { label: "Keyboard Shortcuts", hint: "View hotkeys", kbd: "?", action: function () { openModal("shortcutsModal"); } }
      );
      var sel = document.getElementById("userSelector");
      if (isAdmin && sel) {
        Array.prototype.forEach.call(sel.options, function (opt) {
          items.push({
            label: "View wallet: " + opt.text,
            hint: "Read-only inspection",
            kbd: "",
            action: function () { navigateWithViewAs(opt.value); }
          });
        });
      }
      return items;
    }

    function renderCommands(term) {
      if (!cmdkList) return;
      var q = (term || "").trim().toLowerCase();
      var cmds = buildCommands().filter(function (c) {
        return !q || c.label.toLowerCase().indexOf(q) !== -1 || c.hint.toLowerCase().indexOf(q) !== -1;
      });
      cmdkList.innerHTML = "";
      if (!cmds.length) {
        cmdkList.innerHTML = '<li class="t-small t-muted" style="padding:12px;">No matching actions</li>';
        return;
      }
      cmds.slice(0, 10).forEach(function (cmd, idx) {
        var li = document.createElement("li");
        li.setAttribute("role", "none");
        var btn = document.createElement("button");
        btn.type = "button";
        btn.className = "cmdk-item" + (idx === 0 ? " is-active" : "");
        btn.setAttribute("role", "option");
        btn.innerHTML =
          '<span><strong>' + escapeHtml(cmd.label) + '</strong> <span class="t-xs t-muted" style="margin-left:6px;">' + escapeHtml(cmd.hint) + '</span></span>' +
          (cmd.kbd ? '<span class="vc-kbd">' + escapeHtml(cmd.kbd) + "</span>" : "");
        btn.addEventListener("click", function () {
          closeModal("cmdkModal");
          if (cmd.url) window.location.href = cmd.url;
          else if (cmd.action) cmd.action();
        });
        li.appendChild(btn);
        cmdkList.appendChild(li);
      });
    }

    function openCmdk() {
      renderCommands("");
      if (cmdkInput) cmdkInput.value = "";
      openModal("cmdkModal");
      if (cmdkInput) window.setTimeout(function () { cmdkInput.focus(); }, 20);
    }

    if (cmdkTrigger) cmdkTrigger.addEventListener("click", openCmdk);
    if (cmdkInput) {
      cmdkInput.addEventListener("input", function () { renderCommands(cmdkInput.value); });
      cmdkInput.addEventListener("keydown", function (e) {
        if (e.key === "Enter") {
          var first = cmdkList && cmdkList.querySelector(".cmdk-item");
          if (first) { e.preventDefault(); first.click(); }
        }
      });
    }

    var footerShortcutsBtn = document.getElementById("footerShortcutsBtn");
    if (footerShortcutsBtn) footerShortcutsBtn.addEventListener("click", function () { openModal("shortcutsModal"); });

    var mobileMoreBtn = document.getElementById("mobileMoreBtn");
    if (mobileMoreBtn) mobileMoreBtn.addEventListener("click", function () { openModal("mobileMoreModal"); });

    var mobileOpenCmdk = document.getElementById("mobileOpenCmdk");
    if (mobileOpenCmdk) mobileOpenCmdk.addEventListener("click", function () { closeModal("mobileMoreModal"); openCmdk(); });

    var mobileOpenShortcuts = document.getElementById("mobileOpenShortcuts");
    if (mobileOpenShortcuts) mobileOpenShortcuts.addEventListener("click", function () { closeModal("mobileMoreModal"); openModal("shortcutsModal"); });

    /* Global hotkeys (disabled while typing inside inputs/selects/textareas) */
    var lastGTime = 0;
    document.addEventListener("keydown", function (e) {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        openCmdk();
        return;
      }
      var tag = e.target && e.target.tagName ? e.target.tagName.toLowerCase() : "";
      if (tag === "input" || tag === "textarea" || tag === "select" || (e.target && e.target.isContentEditable)) {
        return;
      }
      if (e.metaKey || e.ctrlKey || e.altKey) return;

      var now = Date.now();
      if (e.key === "?") {
        e.preventDefault();
        openModal("shortcutsModal");
        return;
      }
      if (e.key === "/") {
        e.preventDefault();
        var historySearch = document.getElementById("historySearchId");
        if (historySearch) { historySearch.focus(); } else { openCmdk(); }
        return;
      }
      if (e.key.toLowerCase() === "n") {
        window.location.href = "/transactions/new";
        return;
      }
      if (e.key.toLowerCase() === "g") {
        lastGTime = now;
        return;
      }
      if (now - lastGTime < 850) {
        lastGTime = 0;
        var k = e.key.toLowerCase();
        if (k === "d") window.location.href = "/" + viewAsQuery;
        else if (k === "h") window.location.href = "/history" + viewAsQuery;
        else if (k === "a" && isAdmin) window.location.href = "/audit";
      }
    });
  }

  /* ---------------- Clickable Table Rows ---------------- */
  function initClickableRows() {
    document.querySelectorAll("tr[data-href]").forEach(function (row) {
      row.addEventListener("click", function (e) {
        if (e.target.closest("a, button")) return;
        window.location.href = row.getAttribute("data-href");
      });
    });
  }

  /* ---------------- UI Kit Interactive Demo Toasts ---------------- */
  function initUiKitDemo() {
    document.querySelectorAll("[data-demo-toast]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var variant = btn.getAttribute("data-demo-toast");
        showToast("Sample " + variant + " notification", variant);
      });
    });
  }

  /* ---------------- Dashboard Interactive Area Chart, Range Switcher & Donut ---------------- */
  function initDashboardTabs() {
    var rangeButtons = document.querySelectorAll("[data-trend-range]");
    var panels = document.querySelectorAll(".trend-panel");

    if (panels.length) {
      var activeRange = "30d";
      function syncPanels() {
        panels.forEach(function (panel) {
          var match = panel.getAttribute("data-panel-range") === activeRange;
          panel.classList.toggle("vc-hidden", !match);
        });
        rangeButtons.forEach(function (btn) {
          var isAct = btn.getAttribute("data-trend-range") === activeRange;
          btn.classList.toggle("is-active", isAct);
          btn.setAttribute("aria-selected", String(isAct));
        });
      }
      rangeButtons.forEach(function (btn) {
        btn.addEventListener("click", function () {
          activeRange = btn.getAttribute("data-trend-range");
          syncPanels();
        });
      });
    }

    /* Interactive point tooltips on SVG area chart */
    document.querySelectorAll(".vc-chart-stage").forEach(function (stage) {
      var tip = stage.querySelector(".vc-chart-tooltip");
      if (!tip) return;
      function showTip(dot) {
        var title = dot.getAttribute("data-tip-title") || "Balance";
        var bal = dot.getAttribute("data-tip-bal") || "0";
        var delta = dot.getAttribute("data-tip-delta") || "";
        var iso = dot.getAttribute("data-tip-iso") || "";
        var timeLabel = iso ? formatRelativeTime(iso) : "Baseline";
        tip.innerHTML =
          "<strong>" + escapeHtml(title) + "</strong>" +
          '<div class="t-num" style="margin-top:2px;">Balance: <strong>' + escapeHtml(bal) + "</strong>" +
          (delta && delta !== "Start" ? ' <span class="t-muted">(' + escapeHtml(delta) + ")</span>" : "") +
          "</div>" +
          '<div class="t-xs t-muted">' + escapeHtml(timeLabel) + "</div>";
        var svg = dot.closest("svg");
        var svgRect = svg.getBoundingClientRect();
        var stageRect = stage.getBoundingClientRect();
        var cx = Number(dot.getAttribute("cx") || 280) / 560 * svgRect.width + (svgRect.left - stageRect.left);
        var cy = Number(dot.getAttribute("cy") || 100) / 212 * svgRect.height + (svgRect.top - stageRect.top);
        tip.style.left = Math.max(85, Math.min(stageRect.width - 85, cx)) + "px";
        tip.style.top = Math.max(48, cy) + "px";
        tip.classList.remove("vc-hidden");
      }
      function hideTip() {
        tip.classList.add("vc-hidden");
      }
      stage.querySelectorAll(".vc-chart-dot").forEach(function (dot) {
        dot.addEventListener("mouseenter", function () { showTip(dot); });
        dot.addEventListener("focus", function () { showTip(dot); });
        dot.addEventListener("mouseleave", hideTip);
        dot.addEventListener("blur", hideTip);
      });
    });

    /* Donut slice hover highlight synchronized with legend rows */
    var donutSegments = document.querySelectorAll(".vc-donut-segment");
    var legendRows = document.querySelectorAll("[data-legend-type]");
    function highlightType(targetType) {
      donutSegments.forEach(function (seg) {
        var match = !targetType || seg.getAttribute("data-activity-type") === targetType;
        seg.classList.toggle("is-dimmed", !match);
        seg.setAttribute("stroke-width", targetType && match ? "17" : "14");
      });
    }
    legendRows.forEach(function (row) {
      var t = row.getAttribute("data-legend-type");
      row.addEventListener("mouseenter", function () { highlightType(t); });
      row.addEventListener("mouseleave", function () { highlightType(null); });
    });
    donutSegments.forEach(function (seg) {
      var t = seg.getAttribute("data-activity-type");
      seg.addEventListener("mouseenter", function () { highlightType(t); });
      seg.addEventListener("mouseleave", function () { highlightType(null); });
    });
  }

  /* ---------------- Guided 3-Step Transaction Flow ---------------- */
  function initTransactionWizard() {
    var form = document.getElementById("transactionForm");
    if (!form) return;

    var step1 = document.getElementById("wizardStep1");
    var step2 = document.getElementById("wizardStep2");
    var step3 = document.getElementById("wizardStep3");
    var pill1 = document.getElementById("stepPill1");
    var pill2 = document.getElementById("stepPill2");
    var pill3 = document.getElementById("stepPill3");

    var wizardCard = document.getElementById("txWizardCard");
    var outcomeBox = document.getElementById("txOutcomeContainer");
    var userEmailSelect = document.getElementById("userEmail");
    var adminTargetWrap = document.getElementById("adminTargetSelectWrap");
    var isAdmin = document.body.getAttribute("data-is-admin") === "true";
    var ownEmail = document.body.getAttribute("data-own-email") || (userEmailSelect ? userEmailSelect.value : "");
    var receiverFieldGroup = document.getElementById("receiverFieldGroup");
    var receiverInput = document.getElementById("receiverEmail");
    var verifyReceiverBtn = document.getElementById("verifyReceiverBtn");
    var receiverVerifiedStatus = document.getElementById("receiverVerifiedStatus");
    var assetSelect = document.getElementById("assetCode");
    var assetButtons = document.querySelectorAll("[data-asset-code]");
    var amountInput = document.getElementById("amount");
    var keyInput = document.getElementById("idempotencyKey");
    var copyKeyBtn = document.getElementById("copyIdempotencyBtn");
    var regenerateKeyBtn = document.getElementById("regenerateKeyBtn");
    var maxChip = document.getElementById("maxAmountChip");
    var submitBtn = document.getElementById("submitTxBtn");
    var confirmProceedBtn = document.getElementById("confirmTxProceedBtn");

    var currentStep = 1;
    var balanceByAsset = {};
    var lastLookupEmail = "";
    var lookupDebounceTimer = null;
    assetButtons.forEach(function (btn) {
      balanceByAsset[btn.getAttribute("data-asset-code")] = Number(btn.getAttribute("data-asset-balance") || 0);
    });

    function selectedType() {
      var checked = form.querySelector('input[name="txType"]:checked');
      return checked ? checked.value : "TOPUP";
    }

    function currentAssetBalance() {
      var code = assetSelect ? assetSelect.value : "";
      return Number(balanceByAsset[code] || 0);
    }

    function ensureIdempotencyKey() {
      if (keyInput && !keyInput.value.trim()) {
        keyInput.value = generateUuidV4();
      }
    }

    function setFieldError(inputEl, errorId, msg) {
      var errEl = document.getElementById(errorId);
      if (inputEl) {
        if (msg) inputEl.setAttribute("aria-invalid", "true");
        else inputEl.removeAttribute("aria-invalid");
      }
      if (errEl) {
        errEl.textContent = msg || "";
        errEl.classList.toggle("is-visible", Boolean(msg));
      }
    }

    function refreshLiveBalancesForUser(email) {
      var target = email || ownEmail;
      if (!target) return;
      var url = "/api/v1/balances";
      if (isAdmin && ownEmail && target.toLowerCase() !== ownEmail.toLowerCase()) {
        url += "?email=" + encodeURIComponent(target);
      }
      fetch(url)
        .then(function (r) { return r.ok ? r.json() : []; })
        .then(function (list) {
          if (!Array.isArray(list)) return;
          list.forEach(function (item) {
            balanceByAsset[item.assetCode] = Number(item.balance || 0);
            var label = document.querySelector('[data-balance-label="' + item.assetCode + '"]');
            if (label) label.textContent = formatNumber(item.balance || 0);
          });
          updatePreview();
        })
        .catch(function () {});
    }

    function clearReceiverStatus() {
      lastLookupEmail = "";
      if (receiverVerifiedStatus) {
        receiverVerifiedStatus.textContent = "";
        receiverVerifiedStatus.className = "vc-hidden";
      }
    }

    function verifyReceiverEmail(explicit) {
      if (!receiverInput || !receiverVerifiedStatus) return;
      var email = receiverInput.value.trim();
      if (!email || email.indexOf("@") === -1) {
        if (explicit) {
          setFieldError(receiverInput, "receiverEmailError", "Enter a valid recipient email address.");
        }
        clearReceiverStatus();
        return;
      }
      if (ownEmail && email.toLowerCase() === ownEmail.toLowerCase()) {
        setFieldError(receiverInput, "receiverEmailError", "Recipient must differ from your own account.");
        clearReceiverStatus();
        return;
      }
      setFieldError(receiverInput, "receiverEmailError", "");
      if (!explicit && email.toLowerCase() === lastLookupEmail.toLowerCase()) return;
      lastLookupEmail = email;

      fetch("/api/v1/users/lookup?email=" + encodeURIComponent(email))
        .then(function (r) {
          return r.json().catch(function () { return {}; }).then(function (d) {
            return { status: r.status, ok: r.ok, data: d };
          });
        })
        .then(function (res) {
          if (res.ok && res.data && res.data.displayName) {
            receiverVerifiedStatus.className = "vc-verified-pill";
            receiverVerifiedStatus.textContent = "Verified recipient: " + res.data.displayName;
          } else if (res.status === 429) {
            receiverVerifiedStatus.className = "form-hint";
            receiverVerifiedStatus.style.color = "var(--amber-text)";
            receiverVerifiedStatus.textContent = "Too many lookup checks — wait a moment and try again.";
          } else {
            receiverVerifiedStatus.className = "form-hint";
            receiverVerifiedStatus.style.color = "var(--danger)";
            receiverVerifiedStatus.textContent = "No active wallet found for that email.";
          }
        })
        .catch(function () {
          clearReceiverStatus();
        });
    }

    function syncWalletOwnerMode() {
      if (!userEmailSelect || userEmailSelect.tagName !== "SELECT") return;
      var type = selectedType();
      var forceOwn = type === "SPEND" || type === "TRANSFER";
      if (forceOwn && ownEmail) {
        var changed = userEmailSelect.value.toLowerCase() !== ownEmail.toLowerCase();
        userEmailSelect.value = ownEmail;
        userEmailSelect.disabled = true;
        if (changed) refreshLiveBalancesForUser(ownEmail);
      } else {
        userEmailSelect.disabled = false;
      }
      if (adminTargetWrap) {
        adminTargetWrap.style.opacity = forceOwn ? "0.78" : "1";
      }
    }

    function updatePreview() {
      syncWalletOwnerMode();
      var type = selectedType();
      var isTransfer = type === "TRANSFER";
      var isDebit = type === "SPEND" || isTransfer;
      var avail = currentAssetBalance();
      var rawAmt = Number(amountInput ? amountInput.value : 0);
      var amt = (!isNaN(rawAmt) && rawAmt > 0) ? Math.floor(rawAmt) : 0;
      var after = isDebit ? (avail - amt) : (avail + amt);

      if (receiverFieldGroup) receiverFieldGroup.classList.toggle("vc-hidden", !isTransfer);
      var userLabel = document.getElementById("userEmailLabel");
      if (userLabel) userLabel.textContent = isTransfer ? "Sender wallet" : "Wallet owner";
      var step2Badge = document.getElementById("step2ActionBadge");
      if (step2Badge) step2Badge.textContent = friendlyTypeLabel(type);
      if (maxChip) {
        maxChip.classList.toggle("vc-hidden", !isDebit || avail <= 0);
        maxChip.textContent = "Use max (" + formatNumber(avail) + ")";
      }

      var beforeEl = document.getElementById("previewBefore");
      var afterEl = document.getElementById("previewAfter");
      var deltaEl = document.getElementById("previewDeltaBadge");
      if (beforeEl) beforeEl.textContent = formatNumber(avail);
      if (afterEl) {
        afterEl.textContent = formatNumber(after);
        afterEl.style.color = after < 0 ? "var(--danger)" : "var(--ink)";
      }
      if (deltaEl) {
        deltaEl.textContent = (isDebit ? "-" : "+") + formatNumber(amt);
        deltaEl.className = "badge " + (after < 0 ? "badge-danger" : (isDebit ? "badge-amber" : "badge-success"));
      }
    }

    function showStep(n) {
      currentStep = n;
      [step1, step2, step3].forEach(function (el, idx) {
        if (el) el.classList.toggle("vc-hidden", idx + 1 !== n);
      });
      [pill1, pill2, pill3].forEach(function (pill, idx) {
        if (!pill) return;
        pill.classList.toggle("is-active", idx + 1 === n);
        pill.classList.toggle("is-complete", idx + 1 < n);
      });
      if (n === 3) {
        var type = selectedType();
        var isTransfer = type === "TRANSFER";
        var isDebit = type === "SPEND" || isTransfer;
        var avail = currentAssetBalance();
        var amt = Math.floor(Number(amountInput.value || 0));
        var after = isDebit ? (avail - amt) : (avail + amt);
        document.getElementById("reviewActionLabel").textContent = friendlyTypeLabel(type);
        document.getElementById("reviewPrimaryWalletLabel").textContent = isTransfer ? "From wallet" : "Wallet";
        document.getElementById("reviewSenderEmail").textContent = (userEmailSelect ? userEmailSelect.value : ownEmail);
        var revRecRow = document.getElementById("reviewReceiverRow");
        if (revRecRow) revRecRow.classList.toggle("vc-hidden", !isTransfer);
        if (isTransfer && receiverInput) document.getElementById("reviewReceiverEmail").textContent = receiverInput.value.trim();
        document.getElementById("reviewAmountAsset").textContent = formatNumber(amt) + " " + friendlyAssetLabel(assetSelect.value);
        document.getElementById("reviewBalanceAfter").textContent = formatNumber(after);
      }
    }

    function validateStep2() {
      var ok = true;
      var type = selectedType();
      var sender = userEmailSelect ? userEmailSelect.value : ownEmail;
      var receiver = receiverInput ? receiverInput.value.trim() : "";
      var amt = Number(amountInput ? amountInput.value : 0);

      setFieldError(userEmailSelect, "userEmailError", "");
      setFieldError(receiverInput, "receiverEmailError", "");
      setFieldError(amountInput, "amountError", "");

      if (!sender) {
        setFieldError(userEmailSelect, "userEmailError", "Wallet owner is required.");
        ok = false;
      }
      if (type === "TRANSFER") {
        if (!receiver || receiver.indexOf("@") === -1) {
          setFieldError(receiverInput, "receiverEmailError", "Enter a valid recipient email address.");
          ok = false;
        } else if (receiver.toLowerCase() === sender.toLowerCase()) {
          setFieldError(receiverInput, "receiverEmailError", "Recipient must differ from sender.");
          ok = false;
        }
      }
      if (!Number.isInteger(amt) || amt <= 0) {
        setFieldError(amountInput, "amountError", "Enter a whole number greater than 0.");
        ok = false;
      }
      return ok;
    }

    function renderOutcome(kind, title, message, meta) {
      if (!outcomeBox) return;
      outcomeBox.classList.remove("vc-hidden");
      if (wizardCard) wizardCard.classList.add("vc-hidden");

      var iconSvg = kind === "success"
        ? '<svg class="vc-check-svg" viewBox="0 0 48 48" fill="none" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="24" cy="24" r="20" stroke-opacity="0.22"/><path class="vc-check-path" d="M15 24l6 6 12-13"/></svg>'
        : '<div class="empty-state-icon" style="background:' + (kind === "danger" ? "var(--danger-bg)" : "var(--info-bg)") + ';color:' + (kind === "danger" ? "var(--danger)" : "var(--info)") + ';font-weight:800;font-size:1.3rem;">!</div>';

      var actionsHtml = '<button type="button" id="outcomeAnotherBtn" class="btn btn-primary">New transaction</button>';
      if (meta && meta.txId) {
        actionsHtml += '<a href="/transactions/' + encodeURIComponent(meta.txId) + '" class="btn btn-secondary">Inspect ledger entry</a>';
      }
      if (meta && typeof meta.useMaxBalance === "number" && meta.useMaxBalance > 0) {
        actionsHtml = '<button type="button" id="useMaxRecoveryBtn" class="btn btn-primary" data-recover-max="' + meta.useMaxBalance + '">Use ' + formatNumber(meta.useMaxBalance) + ' instead</button>' + actionsHtml;
      }
      if (meta && meta.allowRetry) {
        actionsHtml = '<button type="button" id="retryNetworkBtn" class="btn btn-primary">Retry safely</button>' + actionsHtml;
      }

      outcomeBox.innerHTML =
        `<div class="outcome-card vc-glass-2 card-enter">` +
          iconSvg +
          `<h2>${escapeHtml(title)}</h2>` +
          `<div>${escapeHtml(message)}</div>` +
          (meta && meta.balanceText ? `<span class="badge badge-neutral t-num">${escapeHtml(meta.balanceText)}</span>` : "") +
          `<div class="page-cta-row" style="justify-content:center;margin-top:8px;">${actionsHtml}</div>` +
        `</div>`;

      var anotherBtn = document.getElementById("outcomeAnotherBtn");
      if (anotherBtn) {
        anotherBtn.addEventListener("click", function () {
          outcomeBox.classList.add("vc-hidden");
          if (wizardCard) wizardCard.classList.remove("vc-hidden");
          if (keyInput) keyInput.value = generateUuidV4();
          refreshLiveBalancesForUser(userEmailSelect.value);
          showStep(1);
        });
      }
      var recoverBtn = document.getElementById("useMaxRecoveryBtn");
      if (recoverBtn) {
        recoverBtn.addEventListener("click", function () {
          amountInput.value = recoverBtn.getAttribute("data-recover-max");
          outcomeBox.classList.add("vc-hidden");
          if (wizardCard) wizardCard.classList.remove("vc-hidden");
          updatePreview();
          showStep(2);
        });
      }
      var retryBtn = document.getElementById("retryNetworkBtn");
      if (retryBtn) {
        retryBtn.addEventListener("click", function () {
          outcomeBox.classList.add("vc-hidden");
          if (wizardCard) wizardCard.classList.remove("vc-hidden");
          executeTransactionRequest();
        });
      }
    }

    function executeTransactionRequest() {
      ensureIdempotencyKey();
      var type = selectedType();
      var isTransfer = type === "TRANSFER";
      var endpoint = isTransfer ? "/api/v1/transfers" : "/api/v1/transactions";
      var targetEmail = userEmailSelect ? userEmailSelect.value : ownEmail;
      var payload;
      if (isTransfer) {
        payload = {
          receiverEmail: receiverInput ? receiverInput.value.trim() : "",
          assetCode: assetSelect.value,
          amount: Number(amountInput.value),
          idempotencyKey: keyInput.value.trim()
        };
      } else {
        payload = {
          type: type,
          assetCode: assetSelect.value,
          amount: Number(amountInput.value),
          idempotencyKey: keyInput.value.trim()
        };
        if (isAdmin && (type === "TOPUP" || type === "BONUS") && targetEmail) {
          payload.email = targetEmail;
        }
      }

      if (submitBtn) { submitBtn.disabled = true; submitBtn.textContent = "Submitting..."; }
      var headers = Object.assign({ "Content-Type": "application/json" }, csrfHeaders());

      fetch(endpoint, { method: "POST", headers: headers, body: JSON.stringify(payload) })
        .then(function (resp) {
          return resp.text().then(function (raw) {
            var data = {};
            try { data = raw ? JSON.parse(raw) : {}; } catch (e) {}
            return { status: resp.status, ok: resp.ok, data: data };
          });
        })
        .then(function (res) {
          if (res.status === 201) {
            showToast("Transaction completed", "success");
            refreshLiveBalancesForUser(userEmailSelect.value);
            renderOutcome("success", "Transaction completed",
              friendlyTypeLabel(type) + " of " + formatNumber(payload.amount) + " " + friendlyAssetLabel(payload.assetCode) + " succeeded.",
              {
                txId: res.data.transactionId,
                email: userEmailSelect.value,
                balanceText: res.data.balanceAfter !== undefined && res.data.balanceAfter !== null
                  ? "New balance: " + formatNumber(res.data.balanceAfter)
                  : null
              });
          } else if (res.status === 200) {
            renderOutcome("info", "Already processed (no duplicate charge)",
              "Safe replay protection returned your previous completed transaction.",
              {
                txId: res.data.transactionId,
                email: userEmailSelect.value,
                balanceText: res.data.balanceAfter !== undefined && res.data.balanceAfter !== null
                  ? "Recorded balance after: " + formatNumber(res.data.balanceAfter)
                  : null
              });
          } else if (res.status === 400 && res.data && String(res.data.message || "").toLowerCase().indexOf("insufficient") !== -1) {
            var avail = currentAssetBalance();
            renderOutcome("danger", "Not enough balance",
              "Your " + friendlyAssetLabel(assetSelect.value) + " wallet currently has " + formatNumber(avail) + " credits available.",
              { useMaxBalance: avail });
          } else {
            renderOutcome("danger", "Could not complete request",
              (res.data && res.data.message) ? res.data.message : "Please review the fields and try again.",
              {});
          }
        })
        .catch(function () {
          renderOutcome("danger", "Connection issue — safe to retry",
            "No response received from VaultCore. Your replay key was kept intact so retrying will not double-charge.",
            { allowRetry: true });
        })
        .finally(function () {
          if (submitBtn) { submitBtn.disabled = false; submitBtn.textContent = "Confirm & submit"; }
        });
    }

    ensureIdempotencyKey();
    syncWalletOwnerMode();
    updatePreview();

    form.querySelectorAll('input[name="txType"]').forEach(function (radio) {
      radio.addEventListener("change", updatePreview);
    });
    assetButtons.forEach(function (btn) {
      btn.addEventListener("click", function () {
        var code = btn.getAttribute("data-asset-code");
        if (assetSelect) assetSelect.value = code;
        assetButtons.forEach(function (b) {
          var sel = b === btn;
          b.classList.toggle("is-selected", sel);
          b.setAttribute("aria-pressed", String(sel));
        });
        updatePreview();
      });
    });
    if (userEmailSelect && userEmailSelect.tagName === "SELECT") {
      userEmailSelect.addEventListener("change", function () {
        refreshLiveBalancesForUser(userEmailSelect.value);
      });
    }
    if (receiverInput) {
      receiverInput.addEventListener("input", function () {
        clearReceiverStatus();
        setFieldError(receiverInput, "receiverEmailError", "");
        if (lookupDebounceTimer) window.clearTimeout(lookupDebounceTimer);
        lookupDebounceTimer = window.setTimeout(function () { verifyReceiverEmail(false); }, 400);
      });
    }
    if (verifyReceiverBtn) {
      verifyReceiverBtn.addEventListener("click", function () { verifyReceiverEmail(true); });
    }
    if (amountInput) amountInput.addEventListener("input", updatePreview);

    document.getElementById("amountMinusBtn").addEventListener("click", function () {
      var cur = Math.max(1, Math.floor(Number(amountInput.value || 10)) - 10);
      amountInput.value = cur;
      updatePreview();
    });
    document.getElementById("amountPlusBtn").addEventListener("click", function () {
      var cur = Math.max(1, Math.floor(Number(amountInput.value || 0)) + 10);
      amountInput.value = cur;
      updatePreview();
    });
    form.querySelectorAll("[data-add-amount]").forEach(function (chip) {
      chip.addEventListener("click", function () {
        amountInput.value = Number(chip.getAttribute("data-add-amount"));
        updatePreview();
      });
    });
    if (maxChip) {
      maxChip.addEventListener("click", function () {
        var avail = currentAssetBalance();
        if (avail > 0) {
          amountInput.value = avail;
          updatePreview();
        }
      });
    }
    if (regenerateKeyBtn) regenerateKeyBtn.addEventListener("click", function () { keyInput.value = generateUuidV4(); });
    if (copyKeyBtn) {
      copyKeyBtn.addEventListener("click", function () {
        if (navigator.clipboard && keyInput) {
          navigator.clipboard.writeText(keyInput.value).then(function () { showToast("Replay key copied", "success"); });
        }
      });
    }

    document.getElementById("step1NextBtn").addEventListener("click", function () { updatePreview(); showStep(2); });
    document.getElementById("step2BackBtn").addEventListener("click", function () { showStep(1); });
    document.getElementById("step2NextBtn").addEventListener("click", function () { if (validateStep2()) showStep(3); });
    document.getElementById("step3BackBtn").addEventListener("click", function () { showStep(2); });

    form.addEventListener("submit", function (e) {
      e.preventDefault();
      if (!validateStep2()) { showStep(2); return; }
      var type = selectedType();
      var amt = Math.floor(Number(amountInput.value || 0));
      var avail = currentAssetBalance();
      var needsConfirm = type === "TRANSFER" || (type === "SPEND" && avail > 0 && amt > avail * 0.5);
      if (needsConfirm) {
        var msg = type === "TRANSFER"
          ? "Send " + formatNumber(amt) + " " + friendlyAssetLabel(assetSelect.value) + " from " + (userEmailSelect ? userEmailSelect.value : ownEmail) + " to " + (receiverInput ? receiverInput.value.trim() : "") + "?"
          : "Use " + formatNumber(amt) + " " + friendlyAssetLabel(assetSelect.value) + " (over half of your " + formatNumber(avail) + " balance)?";
        var bodyEl = document.getElementById("confirmTxBody");
        if (bodyEl) bodyEl.textContent = msg;
        openModal("confirmTxModal");
      } else {
        executeTransactionRequest();
      }
    });

    if (confirmProceedBtn) {
      confirmProceedBtn.addEventListener("click", function () {
        closeModal("confirmTxModal");
        executeTransactionRequest();
      });
    }
  }

  /* ---------------- History Filters, Density & Search ---------------- */
  function initHistoryPage() {
    var table = document.getElementById("historyTable");
    if (!table) return;

    var densityKey = "vc_history_density";
    var saved = "comfortable";
    try { saved = localStorage.getItem(densityKey) || "comfortable"; } catch (e) {}

    function applyDensity(mode) {
      table.classList.toggle("is-compact", mode === "compact");
      document.querySelectorAll("[data-density]").forEach(function (btn) {
        var active = btn.getAttribute("data-density") === mode;
        btn.classList.toggle("is-active", active);
        btn.setAttribute("aria-selected", String(active));
      });
    }

    applyDensity(saved);
    document.querySelectorAll("[data-density]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var mode = btn.getAttribute("data-density");
        try { localStorage.setItem(densityKey, mode); } catch (e) {}
        applyDensity(mode);
      });
    });

    var searchInput = document.getElementById("historySearchId");
    if (searchInput) {
      searchInput.addEventListener("input", function () {
        var q = searchInput.value.trim().toLowerCase();
        table.querySelectorAll("tbody tr[data-tx-id]").forEach(function (row) {
          var id = (row.getAttribute("data-tx-id") || "").toLowerCase();
          row.style.display = !q || id.indexOf(q) !== -1 ? "" : "none";
        });
        document.querySelectorAll(".mobile-tx-card[data-tx-id]").forEach(function (card) {
          var id = (card.getAttribute("data-tx-id") || "").toLowerCase();
          card.style.display = !q || id.indexOf(q) !== -1 ? "" : "none";
        });
      });
    }
  }

  /* ---------------- Transaction Detail Reversal Modal ---------------- */
  function initReversalModal() {
    var openBtn = document.getElementById("openReverseModalBtn");
    var form = document.getElementById("reverseTxForm");
    if (!openBtn || !form) return;

    openBtn.addEventListener("click", function () { openModal("reverseModal"); });

    form.addEventListener("submit", function (e) {
      e.preventDefault();
      var txId = form.getAttribute("data-tx-id");
      var reason = document.getElementById("reversalReason").value.trim();
      var errEl = document.getElementById("reversalError");
      var submitBtn = document.getElementById("confirmReverseSubmitBtn");
      if (submitBtn) { submitBtn.disabled = true; submitBtn.textContent = "Reversing..."; }
      if (errEl) errEl.classList.remove("is-visible");

      var headers = Object.assign({ "Content-Type": "application/json" }, csrfHeaders());
      fetch("/api/v1/transactions/" + encodeURIComponent(txId) + "/reverse", {
        method: "POST",
        headers: headers,
        body: JSON.stringify({ idempotencyKey: generateUuidV4(), reason: reason || null })
      })
        .then(function (r) {
          return r.json().then(function (d) { return { ok: r.ok, data: d }; });
        })
        .then(function (res) {
          if (res.ok && res.data && res.data.transactionId) {
            showToast("Reversal posted", "success");
            window.location.href = "/transactions/" + encodeURIComponent(res.data.transactionId);
          } else {
            if (errEl) {
              errEl.textContent = (res.data && res.data.message) ? res.data.message : "Could not reverse this transaction.";
              errEl.classList.add("is-visible");
            }
          }
        })
        .catch(function () {
          if (errEl) {
            errEl.textContent = "Connection error while submitting reversal.";
            errEl.classList.add("is-visible");
          }
        })
        .finally(function () {
          if (submitBtn) { submitBtn.disabled = false; submitBtn.textContent = "Post reversal"; }
        });
    });
  }

  /* ---------------- Audit Live Run Check ---------------- */
  function initAuditRunCheck() {
    var btn = document.getElementById("runAuditCheckBtn");
    if (!btn) return;
    btn.addEventListener("click", function () {
      btn.disabled = true;
      btn.textContent = "Checking...";
      fetch("/api/v1/audit/reconciliation")
        .then(function (r) { return r.json(); })
        .then(function (data) {
          var ok = Boolean(data.systemBalancesToZero && data.allReconciled);
          var badge = document.getElementById("auditHeroBadge");
          var lastCheckEl = document.getElementById("auditLiveTimestamp");
          if (badge) {
            badge.textContent = ok ? "Balanced" : "Mismatch detected";
            badge.className = "badge " + (ok ? "badge-success" : "badge-danger");
          }
          if (lastCheckEl) {
            lastCheckEl.textContent = "Verified just now";
          }
          showToast(ok ? "Ledger verified — net balance is 0" : "Mismatch detected in ledger!", ok ? "success" : "danger");
        })
        .catch(function () { showToast("Could not run check right now", "danger"); })
        .finally(function () { btn.disabled = false; btn.textContent = "Run check now"; });
    });
  }

  /* ---------------- Admin Setup & User Security Management ---------------- */
  function initAdminForms() {
    var forms = [
      { id: "adminUserForm", url: "/api/v1/admin/users", out: "adminUserResult" },
      { id: "adminAssetForm", url: "/api/v1/admin/assets", out: "adminAssetResult" },
      { id: "adminAccountForm", url: "/api/v1/admin/accounts", out: "adminAccountResult" }
    ];
    forms.forEach(function (cfg) {
      var form = document.getElementById(cfg.id);
      if (!form) return;
      form.addEventListener("submit", function (e) {
        e.preventDefault();
        var body = {};
        new FormData(form).forEach(function (val, key) {
          body[key] = typeof val === "string" ? val.trim() : val;
        });
        var outEl = document.getElementById(cfg.out);
        var headers = Object.assign({ "Content-Type": "application/json" }, csrfHeaders());
        fetch(cfg.url, { method: "POST", headers: headers, body: JSON.stringify(body) })
          .then(function (r) { return r.json().then(function (d) { return { status: r.status, ok: r.ok, data: d }; }); })
          .then(function (res) {
            if (!outEl) return;
            outEl.classList.remove("vc-hidden");
            if (res.ok) {
              var msg = res.status === 201 ? "Created successfully." : "Already exists — returned existing record.";
              outEl.className = "vc-banner vc-banner-success";
              outEl.textContent = msg;
              showToast(msg, "success");
              window.setTimeout(function () { window.location.reload(); }, 900);
            } else {
              outEl.className = "vc-banner vc-banner-danger";
              outEl.textContent = (res.data && res.data.message) ? res.data.message : "Could not save changes.";
            }
          })
          .catch(function () {
            if (outEl) {
              outEl.classList.remove("vc-hidden");
              outEl.className = "vc-banner vc-banner-danger";
              outEl.textContent = "Network error submitting form.";
            }
          });
      });
    });

    var pwdModal = document.getElementById("adminSetPasswordModal");
    var pwdForm = document.getElementById("adminSetPasswordForm");
    if (pwdModal && pwdForm) {
      var userIdInput = document.getElementById("adminSetPasswordUserId");
      var userLabelEl = document.getElementById("adminSetPasswordUserLabel");
      var pwdInput = document.getElementById("adminNewPasswordInput");
      var errEl = document.getElementById("adminSetPasswordError");

      document.querySelectorAll("[data-open-set-password]").forEach(function (btn) {
        btn.addEventListener("click", function () {
          if (userIdInput) userIdInput.value = btn.getAttribute("data-open-set-password") || "";
          if (userLabelEl) {
            userLabelEl.textContent =
              (btn.getAttribute("data-target-user-name") || "User") +
              " (" + (btn.getAttribute("data-target-user-email") || "") + ")";
          }
          if (pwdInput) pwdInput.value = "";
          if (errEl) { errEl.textContent = ""; errEl.classList.remove("is-visible"); }
          openModal("adminSetPasswordModal");
        });
      });

      pwdForm.addEventListener("submit", function (e) {
        e.preventDefault();
        var uid = userIdInput ? userIdInput.value : "";
        var pwd = pwdInput ? pwdInput.value : "";
        var submitBtn = document.getElementById("adminSetPasswordSubmitBtn");
        if (submitBtn) { submitBtn.disabled = true; submitBtn.textContent = "Saving..."; }
        if (errEl) { errEl.textContent = ""; errEl.classList.remove("is-visible"); }

        fetch("/api/v1/admin/users/" + encodeURIComponent(uid) + "/password", {
          method: "POST",
          headers: Object.assign({ "Content-Type": "application/json" }, csrfHeaders()),
          body: JSON.stringify({ password: pwd })
        })
          .then(function (r) { return r.json().then(function (d) { return { ok: r.ok, data: d }; }); })
          .then(function (res) {
            if (res.ok) {
              closeModal("adminSetPasswordModal");
              showToast("User password updated", "success");
              window.setTimeout(function () { window.location.reload(); }, 700);
            } else if (errEl) {
              errEl.textContent = (res.data && res.data.message) ? res.data.message : "Password does not meet security policy.";
              errEl.classList.add("is-visible");
            }
          })
          .catch(function () {
            if (errEl) { errEl.textContent = "Network error saving password."; errEl.classList.add("is-visible"); }
          })
          .finally(function () {
            if (submitBtn) { submitBtn.disabled = false; submitBtn.textContent = "Save password"; }
          });
      });
    }

    document.querySelectorAll("[data-toggle-user-enabled]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var uid = btn.getAttribute("data-toggle-user-enabled");
        var nextEnabled = btn.getAttribute("data-next-enabled") === "true";
        btn.disabled = true;
        fetch("/api/v1/admin/users/" + encodeURIComponent(uid) + "/enabled", {
          method: "POST",
          headers: Object.assign({ "Content-Type": "application/json" }, csrfHeaders()),
          body: JSON.stringify({ enabled: nextEnabled })
        })
          .then(function (r) { return r.json().then(function (d) { return { ok: r.ok, data: d }; }); })
          .then(function (res) {
            if (res.ok) {
              showToast(nextEnabled ? "Account enabled" : "Account disabled", "success");
              window.setTimeout(function () { window.location.reload(); }, 600);
            } else {
              btn.disabled = false;
              showToast((res.data && res.data.message) ? res.data.message : "Could not update user status", "danger");
            }
          })
          .catch(function () {
            btn.disabled = false;
            showToast("Network error updating user", "danger");
          });
      });
    });
  }

  /* Expose lightweight helper API for page scripts initialized in DOMContentLoaded */
  window.VaultCore = {
    escapeHtml: escapeHtml,
    csrfHeaders: csrfHeaders,
    generateUuidV4: generateUuidV4,
    formatNumber: formatNumber,
    formatRelativeTime: formatRelativeTime,
    friendlyAssetLabel: friendlyAssetLabel,
    friendlyTypeLabel: friendlyTypeLabel,
    friendlyStatusLabel: friendlyStatusLabel,
    showToast: showToast,
    openModal: openModal,
    closeModal: closeModal
  };

  document.addEventListener("DOMContentLoaded", function () {
    initVisibilityPause();
    initModals();
    initCursorGlow();
    initTimestamps();
    initCountUp();
    initCopyButtons();
    initUserSwitcher();
    initAccountMenu();
    initPaletteSwitcher();
    initGlossary();
    initOfflineBanner();
    initOnboardingTour();
    initCommandPaletteAndShortcuts();
    initClickableRows();
    initDashboardTabs();
    initTransactionWizard();
    initHistoryPage();
    initReversalModal();
    initAuditRunCheck();
    initAdminForms();
    initUiKitDemo();
  });
})();
