/** Addresses a careers page lists for applicants, each opening the user's own mail app. */
export function ContactList({ label, emails }: { label: string; emails: string[] }) {
  return (
    <p className="mt-1 flex flex-wrap gap-x-2 gap-y-1 text-sm text-ink-2">
      <span>{label}</span>
      {emails.map((address) => (
        <a
          key={address}
          href={`mailto:${address}`}
          className="font-medium break-all text-accent-strong hover:underline"
        >
          {address}
        </a>
      ))}
    </p>
  );
}
