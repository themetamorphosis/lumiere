"use client";

import { useState } from "react";
import { toast } from "sonner";
import { deleteUser, revokeUserSessions, setUserRole, setUserSuspended } from "@/app/actions/admin";
import type { AdminUser } from "@/lib/adminTypes";
import { Button, ConfirmDialog } from "./ui";

type Pending = "suspend" | "restore" | "promote" | "demote" | "revoke" | "delete" | null;

/**
 * Every account-level admin action, each behind a confirmation. The API
 * enforces the real guards (no self-changes, at least one admin remains);
 * the UI just doesn't offer what would be refused.
 */
export default function UserActions({
  user,
  selfId,
  onChanged,
  onDeleted,
  compact,
}: {
  user: AdminUser;
  selfId?: string;
  onChanged: () => void;
  onDeleted?: () => void;
  compact?: boolean;
}) {
  const [pending, setPending] = useState<Pending>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const isSelf = user.id === selfId;
  const suspended = Boolean(user.disabledAt);
  const who = user.handle ? `@${user.handle}` : user.email;

  const run = async (action: () => Promise<{ ok?: true; error?: string }>, success: string, after: () => void) => {
    setBusy(true);
    setError(null);
    const res = await action();
    setBusy(false);
    if (res.error) {
      setError(res.error);
      return;
    }
    setPending(null);
    toast.success(success);
    after();
  };

  const confirm = (typed: string) => {
    switch (pending) {
      case "suspend":
        return run(() => setUserSuspended(user.id, true), `${who} suspended`, onChanged);
      case "restore":
        return run(() => setUserSuspended(user.id, false), `${who} restored`, onChanged);
      case "promote":
        return run(() => setUserRole(user.id, "admin"), `${who} is now an admin`, onChanged);
      case "demote":
        return run(() => setUserRole(user.id, "user"), `${who} is no longer an admin`, onChanged);
      case "revoke":
        return run(() => revokeUserSessions(user.id), `${who} signed out everywhere`, onChanged);
      case "delete":
        return run(() => deleteUser(user.id, typed), `${who} deleted`, onDeleted ?? onChanged);
    }
  };

  const dialogs: Record<Exclude<Pending, null>, { title: string; body: React.ReactNode; label: string; danger?: boolean; requireText?: string }> = {
    suspend: {
      title: "Suspend account",
      body: (
        <>
          <strong className="text-tui-text">{who}</strong> will be signed out immediately, can&apos;t sign in, and their
          public share links stop resolving. Nothing is deleted; you can restore them later.
        </>
      ),
      label: "Suspend",
      danger: true,
    },
    restore: { title: "Restore account", body: <>Let <strong className="text-tui-text">{who}</strong> sign in again.</>, label: "Restore" },
    promote: {
      title: "Make admin",
      body: <><strong className="text-tui-text">{who}</strong> will get full access to this panel, including deleting accounts.</>,
      label: "Make admin",
    },
    demote: { title: "Remove admin", body: <><strong className="text-tui-text">{who}</strong> loses access to this panel.</>, label: "Remove admin", danger: true },
    revoke: {
      title: "Sign out everywhere",
      body: <>Ends every active session for <strong className="text-tui-text">{who}</strong>. They can sign in again.</>,
      label: "Sign out",
    },
    delete: {
      title: "Delete account permanently",
      body: (
        <>
          Deletes <strong className="text-tui-text">{who}</strong> with their library, share links, friendships and messages.
          This cannot be undone.
        </>
      ),
      label: "Delete forever",
      danger: true,
      requireText: user.email,
    },
  };
  const d = pending ? dialogs[pending] : null;

  if (isSelf) {
    return <span className="text-[10px] uppercase text-tui-text-muted">That&apos;s you</span>;
  }

  return (
    <>
      <div className={`flex flex-wrap gap-1.5 ${compact ? "justify-end" : ""}`}>
        {suspended ? (
          <Button onClick={() => setPending("restore")}>Restore</Button>
        ) : (
          <Button variant="danger" onClick={() => setPending("suspend")}>Suspend</Button>
        )}
        {user.role === "admin" ? (
          <Button onClick={() => setPending("demote")}>Remove admin</Button>
        ) : (
          <Button onClick={() => setPending("promote")}>Make admin</Button>
        )}
        {!compact && (
          <>
            <Button onClick={() => setPending("revoke")}>Sign out everywhere</Button>
            <Button variant="danger" onClick={() => setPending("delete")}>Delete</Button>
          </>
        )}
      </div>
      <ConfirmDialog
        open={d !== null}
        title={d?.title ?? ""}
        body={d?.body}
        confirmLabel={d?.label ?? "Confirm"}
        danger={d?.danger}
        requireText={d?.requireText}
        busy={busy}
        error={error}
        onConfirm={confirm}
        onCancel={() => {
          setPending(null);
          setError(null);
        }}
      />
    </>
  );
}
