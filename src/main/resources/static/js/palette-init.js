(function () {
  "use strict";
  try {
    if (window.location.pathname === "/ui-kit" && window.location.search.indexOf("palette=") !== -1) return;
    var saved = localStorage.getItem("vc_ui_palette");
    if (saved === "aurora" || saved === "mint" || saved === "sunrise" || saved === "ocean") {
      document.documentElement.setAttribute("data-palette", saved);
    }
    localStorage.removeItem("vc_selected_email");
  } catch (e) {}
})();
