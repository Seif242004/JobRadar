import { Fragment } from 'react';
import { parseDescription } from './parseDescription';

/** The posting's own words, set out with headings and small bullets instead of one block. */
export function JobDescription({ text }: { text: string }) {
  const blocks = parseDescription(text);
  return (
    <div className="flex max-w-prose flex-col gap-3 leading-7 text-ink-2">
      {blocks.map((b, i) => (
        <Fragment key={i}>
          {b.kind === 'heading' ? (
            <h3 dir="auto" className="pt-2 font-sans text-base font-semibold tracking-normal text-ink">
              {b.text}
            </h3>
          ) : b.kind === 'list' ? (
            <ul className="flex flex-col gap-1.5">
              {b.items.map((item, j) => (
                <li key={j} dir="auto" className="relative ps-4">
                  <span
                    aria-hidden
                    className="absolute top-[0.7em] start-0.5 size-1.5 rounded-full bg-ink-3"
                  />
                  {item}
                </li>
              ))}
            </ul>
          ) : (
            <p dir="auto">{b.text}</p>
          )}
        </Fragment>
      ))}
    </div>
  );
}
