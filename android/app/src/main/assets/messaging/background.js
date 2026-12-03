// Receives batches of cookies from the Skink app (via the GeckoView native-messaging port named
// "browser") and writes them into Gecko's cookie store with the WebExtensions cookies API.
"use strict";

let port = null;

function connect() {
  try {
    port = browser.runtime.connectNative("browser");
  } catch (e) {
    setTimeout(connect, 1000);
    return;
  }
  port.onMessage.addListener(onNativeMessage);
  port.onDisconnect.addListener(() => {
    port = null;
    setTimeout(connect, 1000);
  });
}

function toDetails(c) {
  const host = String(c.host || "").replace(/^\./, "");
  const path = c.path || "/";
  const details = {
    url: (c.secure ? "https://" : "http://") + host + path,
    name: c.name,
    value: c.value,
    path,
    secure: !!c.secure,
    httpOnly: !!c.httpOnly,
  };
  // A leading dot means "domain cookie". Host-only cookies must NOT pass `domain`.
  // __Host- cookies must be host-only, secure and path=/.
  if (String(c.host).startsWith(".") && !String(c.name).startsWith("__Host-")) {
    details.domain = c.host;
  }
  if (["no_restriction", "lax", "strict", "unspecified"].includes(c.sameSite)) {
    details.sameSite = c.sameSite;
  }
  if (typeof c.expiresUnix === "number" && c.expiresUnix > 0) {
    details.expirationDate = c.expiresUnix;
  }
  return details;
}

async function onNativeMessage(msg) {
  if (!msg || msg.type !== "setCookies") return;
  let ok = 0;
  let failed = 0;
  for (const c of msg.cookies || []) {
    try {
      const result = await browser.cookies.set(toDetails(c));
      if (result) ok++; else failed++;
    } catch (e) {
      failed++;
    }
  }
  port && port.postMessage({ type: "setCookiesResult", id: msg.id, ok, failed });
}

// Give the app a moment to register its message delegate, then connect (retries on failure).
setTimeout(connect, 500);
