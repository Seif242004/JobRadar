/** JobRadar's mark: two rings, a sweep and one bright blip near the centre (a fresh, strong fit). */
export function Logo({ size = 28 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 32 32" aria-hidden focusable="false">
      <circle cx="16" cy="16" r="15" fill="var(--scope-bg)" />
      <circle cx="16" cy="16" r="10" fill="none" stroke="var(--scope-ring)" strokeWidth="1.25" />
      <circle cx="16" cy="16" r="14.2" fill="none" stroke="var(--scope-ring)" strokeWidth="1.25" />
      <path d="M16 16 L16 1.5 A14.5 14.5 0 0 1 27.5 7.2 Z" fill="#2fc1b4" opacity="0.35" />
      <path d="M16 16 L27.5 7.2" stroke="#2fc1b4" strokeWidth="1.5" strokeLinecap="round" />
      <circle cx="20.5" cy="11.5" r="2.4" fill="#ff6884" />
    </svg>
  );
}
