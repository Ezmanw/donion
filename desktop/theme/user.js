// Skink user.js - minimal prefs needed for the theme. Nothing here weakens security.
user_pref("toolkit.legacyUserProfileCustomizations.stylesheets", true); // load chrome/userChrome.css
user_pref("svg.context-properties.content.enabled", true);            // lets CSS colour toolbar icons
user_pref("layout.css.has-selector.enabled", true);                   // :has() support for the stylesheet
user_pref("browser.theme.dark-private-windows", true);
user_pref("browser.uidensity", 0);                                    // normal density (layout unchanged)
user_pref("browser.compactmode.show", true);
user_pref("privacy.globalprivacycontrol.enabled", true);
