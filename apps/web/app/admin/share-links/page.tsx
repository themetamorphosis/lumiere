"use client";

import Link from "next/link";
import { useState } from "react";
import { toast } from "sonner";
import { deleteAdminShareLink, listAdminShareLinks } from "@/app/actions/admin";
import type { AdminShareLink } from "@/lib/adminTypes";
import {
  Badge,
  Button,
  ConfirmDialog,
  Empty,
  ErrorNotice,
  LoadingRows,
  PageHeader,
  Pager,
  Panel,
  RefreshButton,
  SearchInput,
  TableWrap,
  formatDate,
  td,
  th,
  useAdminQuery,
} from "@/components/admin/ui";

const LIMIT = 25;

function filtersOf(l: AdminShareLink): string {
  const parts = [
    l.statuses.length ? l.statuses.join("/") : "all statuses",
    l.mediaTypes.length ? l.mediaTypes.join("/") : "all types",
  ];
  if (l.favoritesOnly) parts.push("favorites");
  return parts.join(" · ");
}

export default function AdminShareLinksPage() {
  const [q, setQ] = useState("");
  const [offset, setOffset] = useState(0);
  const [target, setTarget] = useState<AdminShareLink | null>(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const { data, error, loading, refresh } = useAdminQuery(
    () => listAdminShareLinks({ q, limit: LIMIT, offset }),
    `${q}:${offset}`,
  );

  const revoke = async () => {
    if (!target) return;
    setBusy(true);
    const res = await deleteAdminShareLink(target.id);
    setBusy(false);
    if (res.error) return setErr(res.error);
    toast.success(`/share/${target.slug} revoked`);
    setTarget(null);
    void refresh();
  };

  return (
    <>
      <PageHeader title="Share links" subtitle="Public, anonymous views into libraries" actions={<RefreshButton loading={loading} onClick={refresh} />} />
      <Panel>
        <div className="mb-4 flex flex-wrap gap-2">
          <SearchInput
            value={q}
            onChange={(v) => {
              setQ(v);
              setOffset(0);
            }}
            placeholder="Slug, label or owner email"
          />
        </div>
        {error && <ErrorNotice message={error} />}
        {!data && !error && <LoadingRows />}
        {data && data.links.length === 0 && <Empty>No share links</Empty>}
        {data && data.links.length > 0 && (
          <>
            <TableWrap>
              <thead>
                <tr>
                  <th className={th}>Link</th>
                  <th className={th}>Owner</th>
                  <th className={th}>Shows</th>
                  <th className={th}>Created</th>
                  <th className={`${th} text-right`}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {data.links.map((l) => (
                  <tr key={l.id}>
                    <td className={td}>
                      <a href={`/share/${l.slug}`} target="_blank" rel="noreferrer" className="font-bold hover:text-tui-amber">
                        /share/{l.slug}
                      </a>
                      {l.label && <div className="text-[10px] text-tui-text-muted">{l.label}</div>}
                    </td>
                    <td className={td}>
                      <Link href={`/admin/users/${l.owner.id}`} className="hover:text-tui-amber">
                        {l.owner.handle ? `@${l.owner.handle}` : l.owner.email}
                      </Link>
                      {l.owner.suspended && (
                        <span className="ml-1.5">
                          <Badge tone="red">Suspended</Badge>
                        </span>
                      )}
                    </td>
                    <td className={`${td} text-tui-text-muted`}>{filtersOf(l)}</td>
                    <td className={`${td} whitespace-nowrap text-tui-text-muted`}>{formatDate(l.createdAt)}</td>
                    <td className={`${td} text-right`}>
                      <Button
                        variant="danger"
                        onClick={() => {
                          setErr(null);
                          setTarget(l);
                        }}
                      >
                        Revoke
                      </Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableWrap>
            <Pager offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />
          </>
        )}
      </Panel>
      <ConfirmDialog
        open={target !== null}
        title="Revoke share link"
        body={
          <>
            <strong className="text-tui-text">/share/{target?.slug}</strong> stops working immediately for everyone who has it.
            The owner can create a new one.
          </>
        }
        confirmLabel="Revoke"
        danger
        busy={busy}
        error={err}
        onConfirm={revoke}
        onCancel={() => setTarget(null)}
      />
    </>
  );
}
