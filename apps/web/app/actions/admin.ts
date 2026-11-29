"use server";

/**
 * Admin server actions. Every call carries the signed-in user's own session;
 * the API enforces the admin role and answers 404 to anyone else, so nothing
 * here is a privilege boundary on its own.
 */

import { apiErrorMessage } from "@/lib/apiError";
import { authedFetch } from "@/lib/serverFetch";
import type {
  AdminMediaCacheEntry,
  AdminShareLink,
  AdminStats,
  AdminSystem,
  AdminUser,
  AdminUserDetail,
  AuditEntry,
  Page,
  Result,
} from "@/lib/adminTypes";

const NOT_ADMIN = "You do not have access to the admin panel.";

async function get<T>(path: string): Promise<Result<T>> {
  try {
    const res = await authedFetch(`/admin${path}`, { cache: "no-store" });
    if (res.status === 404 && !path.includes("/users/")) return { error: NOT_ADMIN };
    if (!res.ok) return { error: await apiErrorMessage(res, "The admin API is unavailable.") };
    return { data: (await res.json()) as T };
  } catch {
    return { error: "The admin API is unavailable." };
  }
}

async function send(
  method: "PATCH" | "POST" | "DELETE",
  path: string,
  body: unknown,
  fallback: string,
): Promise<{ ok: true; error?: undefined } | { ok?: undefined; error: string }> {
  try {
    const res = await authedFetch(`/admin${path}`, {
      method,
      body: JSON.stringify(body ?? {}),
    });
    if (!res.ok) return { error: await apiErrorMessage(res, fallback) };
    return { ok: true };
  } catch {
    return { error: fallback };
  }
}

function qs(params: Record<string, string | number | undefined | null>): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== "") sp.set(k, String(v));
  }
  const s = sp.toString();
  return s ? `?${s}` : "";
}

export async function getAdminStats(fresh = false) {
  return get<AdminStats>(`/stats${fresh ? "?fresh=true" : ""}`);
}

export async function getAdminSystem() {
  return get<AdminSystem>("/system");
}

export async function listAdminUsers(params: {
  q?: string;
  role?: string;
  status?: string;
  sort?: string;
  limit?: number;
  offset?: number;
}) {
  return get<Page<"users", AdminUser>>(`/users${qs(params)}`);
}

export async function getAdminUser(id: string) {
  return get<AdminUserDetail>(`/users/${encodeURIComponent(id)}`);
}

export async function setUserRole(id: string, role: "user" | "admin") {
  return send("PATCH", `/users/${encodeURIComponent(id)}`, { role }, "Could not change the role.");
}

export async function setUserSuspended(id: string, disabled: boolean) {
  return send(
    "PATCH",
    `/users/${encodeURIComponent(id)}`,
    { disabled },
    disabled ? "Could not suspend the account." : "Could not restore the account.",
  );
}

export async function revokeUserSessions(id: string) {
  return send("POST", `/users/${encodeURIComponent(id)}/revoke-sessions`, {}, "Could not sign the user out.");
}

export async function deleteUser(id: string, confirmEmail: string) {
  return send("DELETE", `/users/${encodeURIComponent(id)}`, { confirmEmail }, "Could not delete the account.");
}

export async function listAdminShareLinks(params: { q?: string; limit?: number; offset?: number }) {
  return get<Page<"links", AdminShareLink>>(`/share-links${qs(params)}`);
}

export async function deleteAdminShareLink(id: string) {
  return send("DELETE", `/share-links/${encodeURIComponent(id)}`, {}, "Could not revoke the link.");
}

export async function listMediaCache(params: { q?: string; mediaType?: string; limit?: number; offset?: number }) {
  return get<Page<"entries", AdminMediaCacheEntry>>(`/media-cache${qs(params)}`);
}

export async function deleteMediaCacheEntry(id: string) {
  return send("DELETE", `/media-cache/${encodeURIComponent(id)}`, {}, "Could not remove the cache entry.");
}

export async function flushCache(scope: "catalogue" | "stats" | "all") {
  return send("POST", "/cache/flush", { scope }, "Could not flush the cache.");
}

export async function listAuditLog(params: { action?: string; targetId?: string; limit?: number; offset?: number }) {
  return get<Page<"entries", AuditEntry>>(`/audit-log${qs(params)}`);
}
