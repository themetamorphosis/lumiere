import { API_BASE } from "@/lib/auth";

/** Uploaded avatars are served by the API, not by Next. */
export function avatarSrc(image: string | null): string | null {
  if (!image) return null;
  if (image.startsWith("/uploads/")) {
    try {
      return new URL(API_BASE).origin + image;
    } catch {
      return image;
    }
  }
  return image;
}

export default function UserAvatar({ name, email, image, size = 28 }: { name: string | null; email: string; image: string | null; size?: number }) {
  const src = avatarSrc(image);
  const initial = (name || email || "?")[0]?.toUpperCase();
  return (
    <span
      className="inline-flex shrink-0 items-center justify-center overflow-hidden border border-tui-border bg-tui-input text-[11px] font-bold text-tui-text-muted"
      style={{ width: size, height: size }}
      aria-hidden
    >
      {src ? (
        // eslint-disable-next-line @next/next/no-img-element
        <img src={src} alt="" className="h-full w-full object-cover" />
      ) : (
        initial
      )}
    </span>
  );
}
