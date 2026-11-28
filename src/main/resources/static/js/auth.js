/* VaultCore Auth Interactions (strict external script-src 'self') */
(function () {
  "use strict";

  function scorePassword(pwd) {
    if (!pwd) return { score: 0, label: "Enter a password", hint: "Use at least 10 characters.", cls: "is-weak" };
    var pts = 0;
    if (pwd.length >= 10) pts += 1;
    if (pwd.length >= 14) pts += 1;
    if (/[a-z]/.test(pwd) && /[A-Z]/.test(pwd)) pts += 1;
    if (/\d/.test(pwd)) pts += 1;
    if (/[^A-Za-z0-9]/.test(pwd)) pts += 1;

    if (pwd.length < 10) {
      return { score: 20, label: "Too short (" + pwd.length + "/10)", hint: "Minimum 10 characters required.", cls: "is-weak" };
    }
    if (pts <= 2) return { score: 45, label: "Fair", hint: "Add uppercase letters, numbers, or symbols to strengthen.", cls: "is-fair" };
    if (pts === 3 || pts === 4) return { score: 75, label: "Good", hint: "Solid length and character mix.", cls: "is-good" };
    return { score: 100, label: "Strong", hint: "Strong passphrase.", cls: "is-strong" };
  }

  function initPasswordToggles() {
    document.querySelectorAll("[data-toggle-password]").forEach(function (btn) {
      var targetId = btn.getAttribute("data-toggle-password");
      var input = targetId ? document.getElementById(targetId) : null;
      if (!input) return;
      btn.addEventListener("click", function () {
        var reveal = input.type === "password";
        input.type = reveal ? "text" : "password";
        btn.setAttribute("aria-pressed", String(reveal));
        btn.setAttribute("aria-label", reveal ? "Hide password" : "Show password");
        var lbl = btn.querySelector("[data-toggle-label]");
        if (lbl) lbl.textContent = reveal ? "Hide" : "Show";
      });
    });
  }

  function initCapsLockNotice() {
    var hint = document.getElementById("capsLockHint");
    var inputs = document.querySelectorAll('input[type="password"], input[data-caps-watch]');
    if (!hint || !inputs.length) return;

    function syncCaps(e) {
      if (typeof e.getModifierState === "function") {
        var on = e.getModifierState("CapsLock");
        hint.classList.toggle("vc-hidden", !on);
      }
    }
    inputs.forEach(function (el) {
      el.addEventListener("keydown", syncCaps);
      el.addEventListener("keyup", syncCaps);
      el.addEventListener("blur", function () { hint.classList.add("vc-hidden"); });
    });
  }

  function initStrengthMeter() {
    var meterWrap = document.getElementById("passwordStrengthMeter");
    var targetId = meterWrap ? meterWrap.getAttribute("data-target-input") : null;
    var input = targetId ? document.getElementById(targetId) : null;
    if (!meterWrap || !input) return;

    var bar = document.getElementById("passwordStrengthBar");
    var text = document.getElementById("passwordStrengthText");
    var hint = document.getElementById("passwordStrengthHint");

    function update() {
      var res = scorePassword(input.value);
      if (bar) {
        bar.style.width = res.score + "%";
        bar.className = "vc-strength-fill " + res.cls;
      }
      if (text) text.textContent = res.label;
      if (hint) hint.textContent = res.hint;
    }
    input.addEventListener("input", update);
    update();

    var confirmId = meterWrap.getAttribute("data-confirm-input");
    var confirmInput = confirmId ? document.getElementById(confirmId) : null;
    var matchHint = document.getElementById("passwordMatchHint");
    if (confirmInput && matchHint) {
      function syncMatch() {
        if (!confirmInput.value) {
          matchHint.textContent = "";
          return;
        }
        var same = input.value === confirmInput.value;
        matchHint.textContent = same ? "Passwords match" : "Passwords do not match yet";
        matchHint.style.color = same ? "var(--success)" : "var(--danger)";
      }
      input.addEventListener("input", syncMatch);
      confirmInput.addEventListener("input", syncMatch);
    }
  }

  function initDemoFillButtons() {
    document.querySelectorAll("[data-fill-demo-email]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var email = btn.getAttribute("data-fill-demo-email") || "";
        var password = btn.getAttribute("data-fill-demo-password") || "";
        var userEl = document.getElementById("username");
        var pwdEl = document.getElementById("password");
        if (userEl) userEl.value = email;
        if (pwdEl) pwdEl.value = password;
        if (userEl) userEl.focus();
      });
    });
  }

  function initAuthSubmitLoading() {
    document.querySelectorAll("[data-auth-form]").forEach(function (form) {
      form.addEventListener("submit", function () {
        var btn = form.querySelector('button[type="submit"]');
        if (btn) {
          btn.disabled = true;
          var loadingText = btn.getAttribute("data-loading-text") || "Working...";
          btn.textContent = loadingText;
        }
      });
    });
  }

  document.addEventListener("DOMContentLoaded", function () {
    initPasswordToggles();
    initCapsLockNotice();
    initStrengthMeter();
    initDemoFillButtons();
    initAuthSubmitLoading();
  });
})();
