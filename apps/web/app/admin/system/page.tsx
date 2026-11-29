"use client";

import { CheckCircle2, XCircle } from "lucide-react";
import { getAdminSystem } from "@/app/actions/admin";
import { ErrorNotice, LoadingRows, PageHeader, Panel, RefreshButton, StatTile, formatDate, useAdminQuery } from "@/components/admin/ui";

function uptime(s: number): string {
  const d = Math.floor(s / 86400);
  const h = Math.floor((s % 86400) / 3600);
  const m = Math.floor((s % 3600) / 60);
  return d ? `${d}d ${h}h` : h ? `${h}h ${m}m` : `${m}m`;
}

/** Status is never color alone: icon + word. */
function Health({ ok, okText = "OK", badText = "Down" }: { ok: boolean; okText?: string; badText?: string }) {
  return ok ? (
    <span className="inline-flex items-center gap-1 text-tui-green">
      <CheckCircle2 className="h-3.5 w-3.5" aria-hidden /> {okText}
    </span>
  ) : (
    <span className="inline-flex items-center gap-1 text-tui-red">
      <XCircle className="h-3.5 w-3.5" aria-hidden /> {badText}
    </span>
  );
}

function Rows({ rows }: { rows: [string, React.ReactNode][] }) {
  return (
    <dl className="divide-y divide-tui-border-muted">
      {rows.map(([k, v]) => (
        <div key={k} className="flex items-center justify-between gap-4 py-2">
          <dt className="uppercase text-tui-text-muted">{k}</dt>
          <dd className="min-w-0 truncate text-right">{v}</dd>
        </div>
      ))}
    </dl>
  );
}

export default function AdminSystemPage() {
  const { data, error, loading, refresh } = useAdminQuery(getAdminSystem, "system");
  const info = data?.redis.info ?? {};
  const hits = Number(info.keyspace_hits ?? 0);
  const misses = Number(info.keyspace_misses ?? 0);
  const hitRate = hits + misses > 0 ? `${Math.round((hits / (hits + misses)) * 100)}%` : "—";

  return (
    <>
      <PageHeader title="System" subtitle="API, Postgres and Redis" actions={<RefreshButton loading={loading} onClick={refresh} />} />
      {error && <ErrorNotice message={error} />}
      {!data && !error && <LoadingRows rows={6} />}
      {data && (
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            <StatTile label="API" value={<Health ok okText="Up" />} hint={`${data.version} · ${data.environment}`} />
            <StatTile label="Postgres" value={<Health ok={data.database.ok} />} hint={data.database.size} />
            <StatTile label="Redis" value={<Health ok={data.redis.ok} badText="Degraded" />} hint={info.used_memory_human ?? "—"} />
            <StatTile label="Uptime" value={uptime(data.uptimeSeconds)} hint={`since ${formatDate(data.startedAt, true)}`} />
          </div>
          <div className="grid gap-6 lg:grid-cols-3">
            <Panel title="API process">
              <Rows
                rows={[
                  ["Go", data.goVersion],
                  ["Goroutines", data.goroutines],
                  ["Heap", `${data.memoryMB} MB`],
                  ["Background queue", `${data.queue.pending} / ${data.queue.capacity}`],
                  ["TMDB key", <Health key="t" ok={data.catalogue.configured} okText="Configured" badText="Missing" />],
                  ["Password-reset mail", <Health key="m" ok={data.mail.configured} okText="Configured" badText="Disabled" />],
                ]}
              />
            </Panel>
            <Panel title="Postgres" accent="purple">
              <Rows
                rows={[
                  ["Version", data.database.version || "—"],
                  ["Size", data.database.size || "—"],
                  ["Pool in use", `${data.database.pool.inUse} / ${data.database.pool.max}`],
                  ["Pool idle", data.database.pool.idle],
                  ["Migrations", (data.database.migrations ?? []).join(", ") || "—"],
                ]}
              />
            </Panel>
            <Panel title="Redis" accent="red">
              {data.redis.ok ? (
                <Rows
                  rows={[
                    ["Version", info.redis_version ?? "—"],
                    ["Memory", info.used_memory_human ?? "—"],
                    ["Clients", info.connected_clients ?? "—"],
                    ["Hit rate", hitRate],
                    ["Keys", info.db0 ?? "—"],
                  ]}
                />
              ) : (
                <p className="text-tui-text-muted">
                  Redis is unreachable. The API keeps serving: rate limits fail open and caches fall through to Postgres and TMDB.
                </p>
              )}
            </Panel>
          </div>
        </div>
      )}
    </>
  );
}
