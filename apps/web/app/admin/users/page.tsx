"use client";

import Link from "next/link";
import { Suspense, useCallback, useState } from "react";
import { useSearchParams } from "next/navigation";
import { listAdminUsers } from "@/app/actions/admin";
import { useSession } from "@/components/SessionProvider";
import UserActions from "@/components/admin/UserActions";
import UserAvatar from "@/components/admin/UserAvatar";
import {
  Badge,
  Empty,
  ErrorNotice,
  LoadingRows,
  PageHeader,
  Pager,
  Panel,
  RefreshButton,
  SearchInput,
  Select,
  TableWrap,
  formatDate,
  relativeTime,
  td,
  th,
} from "@/components/admin/ui";
import { useAdminQuery } from "@/components/admin/ui";

const LIMIT = 25;

function UsersView() {
  const params = useSearchParams();
  const { data: session } = useSession();
  const [q, setQ] = useState(params.get("q") ?? "");
  const [role, setRole] = useState(params.get("role") ?? "");
  const [status, setStatus] = useState(params.get("status") ?? "");
  const [sort, setSort] = useState(params.get("sort") ?? "newest");
  const [offset, setOffset] = useState(0);

  const key = JSON.stringify({ q, role, status, sort, offset });
  const { data, error, loading, refresh } = useAdminQuery(
    () => listAdminUsers({ q, role, status, sort, limit: LIMIT, offset }),
    key,
  );
  const reset = useCallback(<T,>(set: (v: T) => void) => (v: T) => {
    set(v);
    setOffset(0);
  }, []);

  return (
    <>
      <PageHeader title="Users" subtitle="Search, suspend, promote, delete" actions={<RefreshButton loading={loading} onClick={refresh} />} />
      <Panel>
        <div className="mb-4 flex flex-wrap items-center gap-2">
          <SearchInput value={q} onChange={reset(setQ)} placeholder="Email, name, @handle or id" />
          <Select
            label="Role"
            value={role}
            onChange={reset(setRole)}
            options={[
              { value: "", label: "All roles" },
              { value: "admin", label: "Admins" },
              { value: "user", label: "Users" },
            ]}
          />
          <Select
            label="Status"
            value={status}
            onChange={reset(setStatus)}
            options={[
              { value: "", label: "Any status" },
              { value: "active", label: "Active" },
              { value: "suspended", label: "Suspended" },
            ]}
          />
          <Select
            label="Sort"
            value={sort}
            onChange={reset(setSort)}
            options={[
              { value: "newest", label: "Newest" },
              { value: "oldest", label: "Oldest" },
              { value: "lastLogin", label: "Last sign-in" },
              { value: "email", label: "Email A–Z" },
            ]}
          />
        </div>
        {error && <ErrorNotice message={error} />}
        {!data && !error && <LoadingRows />}
        {data && data.users.length === 0 && <Empty>No users match</Empty>}
        {data && data.users.length > 0 && (
          <>
            <TableWrap>
              <thead>
                <tr>
                  <th className={th}>User</th>
                  <th className={th}>Role</th>
                  <th className={th}>Items</th>
                  <th className={th}>Joined</th>
                  <th className={th}>Last sign-in</th>
                  <th className={`${th} text-right`}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {data.users.map((u) => (
                  <tr key={u.id} className={u.disabledAt ? "opacity-60" : ""}>
                    <td className={td}>
                      <Link href={`/admin/users/${u.id}`} className="flex items-center gap-2.5 min-w-0 hover:text-tui-amber">
                        <UserAvatar name={u.name} email={u.email} image={u.image} />
                        <span className="min-w-0">
                          <span className="block truncate font-bold">{u.name || u.email}</span>
                          <span className="block truncate text-[10px] text-tui-text-muted">
                            {u.email}
                            {u.handle && ` · @${u.handle}`}
                          </span>
                        </span>
                      </Link>
                    </td>
                    <td className={td}>
                      <div className="flex flex-wrap gap-1">
                        {u.role === "admin" ? <Badge tone="amber">Admin</Badge> : <Badge>User</Badge>}
                        {u.disabledAt && <Badge tone="red">Suspended</Badge>}
                      </div>
                    </td>
                    <td className={`${td} tabular-nums`}>{u.itemCount.toLocaleString()}</td>
                    <td className={`${td} whitespace-nowrap text-tui-text-muted`}>{formatDate(u.createdAt)}</td>
                    <td className={`${td} whitespace-nowrap text-tui-text-muted`}>{relativeTime(u.lastLoginAt)}</td>
                    <td className={`${td} text-right`}>
                      <UserActions user={u} selfId={session?.user.id} onChanged={refresh} compact />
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

export default function AdminUsersPage() {
  return (
    <Suspense fallback={<LoadingRows />}>
      <UsersView />
    </Suspense>
  );
}
