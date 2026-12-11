import { assetLinks } from "@/lib/assetLinks";

// Read per request, so the fingerprint can be set without rebuilding.
export const dynamic = "force-dynamic";

export function GET() {
  return Response.json(assetLinks(process.env.ANDROID_CERT_SHA256), {
    headers: { "Cache-Control": "public, max-age=3600" },
  });
}
