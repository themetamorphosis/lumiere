import { afterEach, describe, expect, it } from "vitest";

import { GET } from "@/app/.well-known/assetlinks.json/route";
import { ANDROID_PACKAGES, assetLinks } from "@/lib/assetLinks";

const CERT = "AA:BB:CC";

describe("assetLinks", () => {
  it("claims nothing without a fingerprint", () => {
    expect(assetLinks(undefined)).toEqual([]);
    expect(assetLinks("")).toEqual([]);
    expect(assetLinks(" , ")).toEqual([]);
  });

  it("names the release and debug apps with every certificate, tidied", () => {
    const links = assetLinks(` ${CERT.toLowerCase()} , DD:EE `);
    expect(links.map((l) => l.target.package_name)).toEqual(ANDROID_PACKAGES);
    for (const link of links) {
      expect(link.relation).toEqual(["delegate_permission/common.handle_all_urls"]);
      expect(link.target.namespace).toBe("android_app");
      expect(link.target.sha256_cert_fingerprints).toEqual([CERT, "DD:EE"]);
    }
  });
});

describe("GET /.well-known/assetlinks.json", () => {
  afterEach(() => {
    delete process.env.ANDROID_CERT_SHA256;
  });

  it("serves the statement from the environment", async () => {
    process.env.ANDROID_CERT_SHA256 = CERT;
    const res = GET();
    expect(res.headers.get("cache-control")).toBe("public, max-age=3600");
    expect(await res.json()).toEqual(assetLinks(CERT));
  });

  it("serves an empty list when no certificate is set", async () => {
    expect(await GET().json()).toEqual([]);
  });
});
