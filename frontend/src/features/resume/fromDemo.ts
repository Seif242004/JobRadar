import { DEMO_URL } from '@/features/auth/demo';
import { resumeSchema, type Resume } from './model';
import { RESUME_KEY } from './storage';

/** Where the demo, on the same address, keeps its CV (lib/storageScope). */
const DEMO_KEY = `jobradar.demo:${RESUME_KEY}`;

/**
 * The CV a visitor checked in the demo before they had an account, so they need not add it twice. The demo's
 * own sample person was never uploaded or pasted, which is how the two are told apart.
 */
export function cvFromDemo(demoUrl = DEMO_URL): Resume | null {
  if (!demoUrl) return null;
  try {
    const parsed = resumeSchema.safeParse(JSON.parse(localStorage.getItem(DEMO_KEY) ?? 'null'));
    if (!parsed.success) return null;
    return parsed.data.origin === 'pdf' || parsed.data.look === 'clean' ? parsed.data : null;
  } catch {
    return null;
  }
}
