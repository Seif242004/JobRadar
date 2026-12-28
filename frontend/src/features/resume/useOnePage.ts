import { useEffect, useState } from 'react';
import type { CvPlan } from '@/api/tailoring';
import type { Resume } from './model';
import type { OnePage } from './onePage';
import type { OriginalFile } from './originalFile';
import type { JobForTailoring } from './tailor';

export interface ToTailor {
  base: Resume;
  main: Resume | null;
  job: JobForTailoring;
  plan: CvPlan | null;
}

/** The tailored CV with its one-page PDF and Word file. The last one stays up while the next is made. */
export function useOnePage(what: ToTailor | null, original: OriginalFile | null) {
  const [state, setState] = useState<{ made: OnePage | null; from: ToTailor | null; failed: boolean }>({
    made: null,
    from: null,
    failed: false,
  });
  useEffect(() => {
    if (!what) return;
    let live = true;
    void import('./onePage')
      .then(({ tailorToOnePage }) => tailorToOnePage({ ...what, file: original?.bytes ?? null }))
      .then(
        (made) => live && setState({ made, from: what, failed: false }),
        () => live && setState({ made: null, from: what, failed: true }),
      );
    return () => {
      live = false;
    };
  }, [what, original]);
  return { made: state.made, busy: state.from !== what, failed: state.failed };
}
