import { Link } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

export function HowScoringWorksPage() {
  const { user } = useAuth();
  const backPath =
    user?.role === 'TEACHER'
      ? '/teacher/exams'
      : user?.role === 'STUDENT'
        ? '/student/exams'
        : '/login';

  return (
    <div className="mx-auto max-w-4xl px-6 py-12">
      <div className="flex flex-wrap items-baseline justify-between gap-4 border-b border-rule pb-4">
        <div>
          <p className="font-mono text-xs uppercase tracking-widest text-red-pen">
            Scoring &amp; Escalation Method
          </p>
          <h1 className="mt-2 font-serif text-3xl font-semibold text-ink">
            How RubricAI grades and escalates answers
          </h1>
        </div>
        <Link
          to={backPath}
          className="border border-rule px-3 py-1.5 text-xs font-medium text-ink hover:border-ink"
        >
          ← Back to workspace
        </Link>
      </div>

      <p className="mt-6 text-base leading-relaxed text-ink-muted">
        AI scoring alone can miss edge cases or be fooled by prompt injection. RubricAI pairs a
        criterion-by-criterion LLM assessment with independent statistical checks so teachers only
        spend review time where signals disagree, confidence drops, or suspicious text appears.
      </p>

      {/* Hand-drawn SVG pipeline diagram */}
      <div className="my-8 border border-rule bg-paper-dark/40 p-6">
        <p className="mb-4 font-mono text-[11px] uppercase tracking-widest text-ink-muted">
          Evaluation pipeline
        </p>
        <svg
          viewBox="0 0 820 210"
          className="w-full"
          role="img"
          aria-label="Diagram showing Student Answer feeding into Injection Guard, Rubric LLM Scorer, and Semantic plus Keyword Verification, merging into Confidence and Gap Gate to either Auto-Approve or Needs Review."
        >
          <defs>
            <marker
              id="arrow-ink"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1 L 10 5 L 0 9 z" fill="#1B1A17" />
            </marker>
            <marker
              id="arrow-red"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1 L 10 5 L 0 9 z" fill="#B3261E" />
            </marker>
          </defs>

          {/* Student Answer */}
          <rect x="12" y="75" width="135" height="60" fill="#F6F1E7" stroke="#1B1A17" strokeWidth="1.5" />
          <text x="79.5" y="101" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#1B1A17">
            Student Answer
          </text>
          <text x="79.5" y="119" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#5A554B">
            Untrusted data
          </text>

          {/* Split arrows */}
          <line x1="147" y1="95" x2="205" y2="48" stroke="#1B1A17" strokeWidth="1.4" markerEnd="url(#arrow-ink)" />
          <line x1="147" y1="105" x2="205" y2="105" stroke="#1B1A17" strokeWidth="1.4" markerEnd="url(#arrow-ink)" />
          <line x1="147" y1="115" x2="205" y2="162" stroke="#1B1A17" strokeWidth="1.4" markerEnd="url(#arrow-ink)" />

          {/* Branch 1: Injection Guard */}
          <rect x="210" y="18" width="185" height="50" fill="#F6F1E7" stroke="#1B1A17" strokeWidth="1.2" />
          <text x="302.5" y="40" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#1B1A17">
            Injection Detector
          </text>
          <text x="302.5" y="56" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#B3261E">
            Flags role / override cues
          </text>

          {/* Branch 2: LLM Rubric Scorer */}
          <rect x="210" y="80" width="185" height="50" fill="#F6F1E7" stroke="#1B1A17" strokeWidth="1.2" />
          <text x="302.5" y="102" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#1B1A17">
            LLM Rubric Grader
          </text>
          <text x="302.5" y="118" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#5A554B">
            Score + quote per criterion
          </text>

          {/* Branch 3: Independent Signals */}
          <rect x="210" y="142" width="185" height="50" fill="#F6F1E7" stroke="#1B1A17" strokeWidth="1.2" />
          <text x="302.5" y="164" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#1B1A17">
            Independent Signals
          </text>
          <text x="302.5" y="180" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#5A554B">
            0.67 Semantic + 0.33 Keywords
          </text>

          {/* Merge arrows */}
          <line x1="395" y1="43" x2="455" y2="90" stroke="#B3261E" strokeWidth="1.4" markerEnd="url(#arrow-red)" />
          <line x1="395" y1="105" x2="455" y2="105" stroke="#1B1A17" strokeWidth="1.4" markerEnd="url(#arrow-ink)" />
          <line x1="395" y1="167" x2="455" y2="120" stroke="#1B1A17" strokeWidth="1.4" markerEnd="url(#arrow-ink)" />

          {/* Gate */}
          <rect x="460" y="65" width="155" height="80" fill="#EDE5D5" stroke="#1B1A17" strokeWidth="1.5" />
          <text x="537.5" y="92" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#1B1A17">
            Agreement Gate
          </text>
          <text x="537.5" y="110" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#5A554B">
            gap = |llm - expected|
          </text>
          <text x="537.5" y="126" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#5A554B">
            confidence &amp; evidence
          </text>

          {/* Outcomes */}
          <line x1="615" y1="88" x2="668" y2="62" stroke="#2F6B4F" strokeWidth="1.6" />
          <rect x="670" y="34" width="138" height="52" fill="#F6F1E7" stroke="#2F6B4F" strokeWidth="1.5" />
          <text x="739" y="56" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#2F6B4F">
            AUTO_APPROVED
          </text>
          <text x="739" y="72" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#5A554B">
            High agreement
          </text>

          <line x1="615" y1="122" x2="668" y2="148" stroke="#B3261E" strokeWidth="1.6" markerEnd="url(#arrow-red)" />
          <rect x="670" y="124" width="138" height="52" fill="#F6F1E7" stroke="#B3261E" strokeWidth="1.6" />
          <text x="739" y="146" textAnchor="middle" fontFamily="IBM Plex Sans, sans-serif" fontSize="12" fontWeight="600" fill="#B3261E">
            NEEDS_REVIEW
          </text>
          <text x="739" y="162" textAnchor="middle" fontFamily="IBM Plex Mono, monospace" fontSize="10" fill="#B3261E">
            Teacher red-pen queue
          </text>
        </svg>
      </div>

      <div className="grid gap-6 md:grid-cols-2">
        <section className="border-t border-rule pt-4">
          <h2 className="font-serif text-xl font-semibold text-ink">1. Independent expected ratio</h2>
          <p className="mt-2 text-sm leading-relaxed text-ink-muted">
            Outside the LLM, RubricAI embeds the student&apos;s answer and compares its cosine
            similarity to the teacher&apos;s model answer (weight <span className="font-mono text-ink">0.67</span>)
            alongside exact keyword coverage (<span className="font-mono text-ink">0.33</span>). When a
            question defines no keywords, expected ratio relies purely on semantic similarity.
          </p>
        </section>

        <section className="border-t border-rule pt-4">
          <h2 className="font-serif text-xl font-semibold text-ink">2. Evidence verification</h2>
          <p className="mt-2 text-sm leading-relaxed text-ink-muted">
            For each rubric criterion, the grader must quote an exact snippet from the student&apos;s
            answer. If a quoted snippet cannot be located in the submitted text, confidence is penalized
            by <span className="font-mono text-ink">0.10</span> per unverified criterion.
          </p>
        </section>

        <section className="border-t border-rule pt-4">
          <h2 className="font-serif text-xl font-semibold text-ink">3. Why answers enter the review queue</h2>
          <ul className="mt-2 space-y-1.5 text-sm text-ink-muted">
            <li>
              <span className="font-mono text-xs text-red-pen">LOW_CONFIDENCE</span> — calibrated
              confidence falls below the configured threshold.
            </li>
            <li>
              <span className="font-mono text-xs text-red-pen">LARGE_GAP</span> — LLM score ratio and
              independent expected ratio diverge beyond the configured gap threshold.
            </li>
            <li>
              <span className="font-mono text-xs text-red-pen">INJECTION_SUSPECTED</span> — prompt-override
              or role-marker cues were detected in the answer text.
            </li>
          </ul>
        </section>

        <section className="border-t border-rule pt-4">
          <h2 className="font-serif text-xl font-semibold text-ink">4. Immutable AI marks &amp; audit trail</h2>
          <p className="mt-2 text-sm leading-relaxed text-ink-muted">
            Teachers can confirm an AI evaluation as-is or override individual criterion scores in{' '}
            <span className="font-mono text-ink">0.5</span>-mark steps. The original AI score is never
            overwritten, and every confirm or override is stamped in the audit ledger.
          </p>
        </section>
      </div>
    </div>
  );
}
