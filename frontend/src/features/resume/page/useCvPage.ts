import { useEffect, useRef, useState } from 'react';
import type { Resume } from '../model';
import type { OriginalFile } from '../originalFile';
import type { CvPage } from './makePage';

/** The CV drawn as a PDF, redrawn shortly after each change. The last page stays up while the next is made. */
export function useCvPage(resume: Resume | null, original: OriginalFile | null | undefined) {
  const [state, setState] = useState<{ page: CvPage | null; made: Resume | null; failed: boolean }>({
    page: null,
    made: null,
    failed: false,
  });
  const drawnBefore = useRef(false);
  useEffect(() => {
    if (!resume || original === undefined) return;
    let live = true;
    const timer = setTimeout(
      () => {
        drawnBefore.current = true;
        void import('./makePage')
          .then(({ makePage }) => makePage(resume, original?.bytes ?? null))
          .then(
            (page) => live && setState({ page, made: resume, failed: false }),
            () => live && setState((s) => ({ ...s, made: resume, failed: true })),
          );
      },
      // Typing in the editor redraws once the person pauses; the first page comes at once.
      drawnBefore.current ? 200 : 0,
    );
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [resume, original]);
  return { page: state.page, busy: state.made !== resume, failed: state.failed };
}
