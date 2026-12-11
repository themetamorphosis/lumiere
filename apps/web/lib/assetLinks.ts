/** Android package names the share and reset links may open: release, then the debug build. */
export const ANDROID_PACKAGES = ["com.lumiere.app", "com.lumiere.app.debug"];

/**
 * The Digital Asset Links statement that lets Android open `/share/…` and
 * `/reset-password` links in the app without asking. `fingerprints` is the
 * comma-separated SHA-256 of the app's signing certificate; with none, nothing
 * is claimed and the links stay in the browser.
 */
export function assetLinks(fingerprints: string | undefined) {
  const certs = (fingerprints ?? "")
    .split(",")
    .map((f) => f.trim().toUpperCase())
    .filter(Boolean);
  if (certs.length === 0) return [];
  return ANDROID_PACKAGES.map((packageName) => ({
    relation: ["delegate_permission/common.handle_all_urls"],
    target: {
      namespace: "android_app",
      package_name: packageName,
      sha256_cert_fingerprints: certs,
    },
  }));
}
