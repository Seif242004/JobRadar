import { POINTS, review, type CheckId } from './coach/review';
import { coveredByAnother, extractKeywords, mentionsAny, normalize } from './keywords';
import { resumeToText, type Resume } from './model';

/**
 * A CV against a job, run entirely in the browser: how many of the posting's skills it names, together
 * with the review of the CV itself (coach/review.ts).
 */

export type { CheckId };

export interface Check {
  id: CheckId;
  /** 0 to 1: how much of this check passes. */
  score: number;
  /** How much the check counts in the format score. */
  weight: number;
  /** What it lost points for; empty when the check passes. */
  fixes: string[];
}

export interface KeywordResult {
  term: string;
  /** 2 for a known skill or tool, 1 for a word the posting repeats. */
  weight: number;
  /** A known skill or tool (the only kind listed as missing). */
  skill: boolean;
  found: boolean;
}

export interface AtsReport {
  /** 0 to 100. With a job: half keywords, half format. Without one: format only. */
  score: number;
  formatScore: number;
  keywordScore: number | null;
  keywords: KeywordResult[];
  checks: Check[];
  words: number;
  bulletCount: number;
}

/** The full report. Pass the posting's text to include keyword matching. */
export function analyze(resume: Resume, jobText = ''): AtsReport {
  const own = review(resume);
  const formatScore = own.score;
  const checks = (Object.keys(POINTS) as CheckId[]).map((id): Check => {
    const found = own.findings.flatMap((f) =>
      f.reasons.filter((x) => x.check === id).map((x) => ({ title: x.title, place: f.place })),
    );
    return {
      id,
      weight: POINTS[id],
      score: own.left[id] / POINTS[id],
      fixes: [...new Set(found.map((f) => (f.place ? `${f.title} (${f.place})` : f.title)))],
    };
  });

  const haystack = normalize(resumeToText(resume));
  const asked = jobText.trim() ? extractKeywords(jobText) : [];
  const terms = asked.map((k) => k.term);
  const keywords = asked
    .map((k) => ({ ...k, skill: k.weight === 2, found: mentionsAny(haystack, k.term) }))
    .filter((k) => k.found || !coveredByAnother(jobText, haystack, k.term, terms));
  const kwWeight = keywords.reduce((s, k) => s + k.weight, 0);
  const keywordScore = keywords.length
    ? Math.round((100 * keywords.filter((k) => k.found).reduce((s, k) => s + k.weight, 0)) / kwWeight)
    : null;

  return {
    score: keywordScore === null ? formatScore : Math.round((formatScore + keywordScore) / 2),
    formatScore,
    keywordScore,
    keywords,
    checks,
    words: own.words,
    bulletCount: own.bullets,
  };
}
