import { Fragment, type ReactNode } from 'react';

/**
 * Short facts on one line ("Acme · Cairo · Remote"), each in its own <bdi>. A place name in Arabic
 * next to English otherwise flips the order of the whole line; isolating each part keeps it as
 * written.
 */
export function Joined({
  parts,
  separator = ' · ',
}: {
  parts: (string | null | undefined)[];
  separator?: ReactNode;
}) {
  const shown = parts.filter((p): p is string => Boolean(p));
  return (
    <>
      {shown.map((p, i) => (
        <Fragment key={`${i}-${p}`}>
          {i > 0 && separator}
          <bdi>{p}</bdi>
        </Fragment>
      ))}
    </>
  );
}
