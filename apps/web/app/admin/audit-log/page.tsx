"use client";

import Link from "next/link";
import { useState } from "react";
import { listAuditLog } from "@/app/actions/admin";
import {
  Badge,
  Empty,
  ErrorNotice,
  LoadingRows,
  PageHeader,
  Pager,
  Panel,
  RefreshButton,
  Select,
  TableWrap,
  formatDate,
  td,
  th,
  useAdminQuery,
} from "@/components/admin/ui";

const LIMIT = 50;

function tone(action: string): "red" | "amber" | "green" | "default" {
  if (action.endsWith(".delete") || action === "user.suspend") return "red";
  if (action === "user.role") return "amber";
  if (action === "user.restore") return "green";
  return "default";
}

function describe(details: Record<string, unknown>): string {
  return Object.entries(details)
    .filter(([, v]) => v !== null && v !== undefined && v !== "")
    .map(([k, v]) => `${k}: ${typeof v === "object" ? JSON.stringify(v) : String(v)}`)
    .join(" · ");
}

export default function AdminAuditLogPage() {
  const [action, setAction] = useState("");
  const [offset, setOffset] = useState(0);
  const { data, error, loading, refresh } = useAdminQuery(() => listAuditLog({ action, limit: LIMIT, offset }), `${action}:${offset}`);

  return (
    <>
      <PageHeader title="Audit log" subtitle="Every admin action, recorded with the change" actions={<RefreshButton loading={loading} onClick={refresh} />} />
      <Panel>
        <div className="mb-4">
          <Select
            label="Action"
            value={action}
            onChange={(v) => {
              setAction(v);
              setOffset(0);
            }}
            options={[
              { value: "", label: "All actions" },
              { value: "user.", label: "Accounts" },
              { value: "share_link.", label: "Share links" },
              { value: "media_cache.", label: "Media cache" },
              { value: "cache.", label: "Redis" },
            ]}
          />
        </div>
        {error && <ErrorNotice message={error} />}
        {!data && !error && <LoadingRows />}
        {data && data.entries.length === 0 && <Empty>Nothing recorded yet</Empty>}
        {data && data.entries.length > 0 && (
          <>
            <TableWrap>
              <thead>
                <tr>
                  <th className={th}>When</th>
                  <th className={th}>Admin</th>
                  <th className={th}>Action</th>
                  <th className={th}>Details</th>
                </tr>
              </thead>
              <tbody>
                {data.entries.map((e) => (
                  <tr key={e.id}>
                    <td className={`${td} whitespace-nowrap text-tui-text-muted`}>{formatDate(e.createdAt, true)}</td>
                    <td className={td}>{e.actorEmail}</td>
                    <td className={td}>
                      <Badge tone={tone(e.action)}>{e.action}</Badge>
                    </td>
                    <td className={`${td} text-tui-text-muted`}>
                      {e.targetType === "user" && e.targetId && e.action !== "user.delete" ? (
                        <Link href={`/admin/users/${e.targetId}`} className="hover:text-tui-amber">
                          {describe(e.details) || e.targetId}
                        </Link>
                      ) : (
                        describe(e.details) || e.targetId || "—"
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableWrap>
            <Pager offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />
          </>
        )}
      </Panel>
    </>
  );
}
