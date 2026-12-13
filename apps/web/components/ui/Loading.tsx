import { Loader2 } from "lucide-react";

/** Waiting for something: the one loading animation, faded in and announced. */
export default function Loading({ label = "Loading", className = "py-16" }: { label?: string; className?: string }) {
  return (
    <div role="status" aria-label={label} className={`fade-in flex w-full items-center justify-center text-tui-text-muted ${className}`}>
      <Loader2 className="h-8 w-8 animate-spin" aria-hidden />
    </div>
  );
}
