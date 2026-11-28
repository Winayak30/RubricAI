import React from 'react';

export interface EvidenceSpan {
  quote: string;
  criterionLabel?: string;
}

interface HighlightedTextProps {
  text: string;
  spans: EvidenceSpan[];
  activeQuote?: string | null;
}

interface Range {
  start: number;
  end: number;
  isActive: boolean;
  label?: string;
}

function findQuoteRange(source: string, quote: string): { start: number; end: number } | null {
  const trimmed = quote.trim();
  if (!trimmed) return null;

  const exactIdx = source.indexOf(trimmed);
  if (exactIdx !== -1) {
    return { start: exactIdx, end: exactIdx + trimmed.length };
  }

  const lowerSource = source.normalize('NFKC').toLowerCase();
  const lowerQuote = trimmed.normalize('NFKC').toLowerCase();
  const ciIdx = lowerSource.indexOf(lowerQuote);
  if (ciIdx !== -1 && lowerSource.length === source.length) {
    return { start: ciIdx, end: ciIdx + lowerQuote.length };
  }

  const tokens = trimmed.split(/\s+/).filter(Boolean);
  if (tokens.length >= 2) {
    const escaped = tokens.map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
    const pattern = new RegExp(escaped.join('\\s+'), 'i');
    const match = pattern.exec(source);
    if (match && match.index !== undefined) {
      return { start: match.index, end: match.index + match[0].length };
    }
  }

  return null;
}

export function HighlightedText({
  text,
  spans,
  activeQuote = null,
}: HighlightedTextProps) {
  const rawRanges: Range[] = [];
  for (const span of spans) {
    if (!span.quote || !span.quote.trim()) continue;
    const found = findQuoteRange(text, span.quote);
    if (found) {
      const isActive =
        activeQuote !== null &&
        span.quote.trim().toLowerCase() === activeQuote.trim().toLowerCase();
      rawRanges.push({
        start: found.start,
        end: found.end,
        isActive,
        label: span.criterionLabel,
      });
    }
  }

  if (rawRanges.length === 0) {
    return (
      <div className="answer-prose whitespace-pre-wrap text-ink">{text}</div>
    );
  }

  rawRanges.sort((a, b) => a.start - b.start || b.end - a.end);

  const merged: Range[] = [];
  for (const r of rawRanges) {
    const prev = merged[merged.length - 1];
    if (!prev || r.start >= prev.end) {
      merged.push({ ...r });
    } else {
      prev.end = Math.max(prev.end, r.end);
      prev.isActive = prev.isActive || r.isActive;
      if (r.label && prev.label && !prev.label.includes(r.label)) {
        prev.label = `${prev.label}; ${r.label}`;
      }
    }
  }

  const parts: React.ReactNode[] = [];
  let cursor = 0;
  merged.forEach((range, idx) => {
    if (range.start > cursor) {
      parts.push(
        <React.Fragment key={`t-${idx}`}>{text.slice(cursor, range.start)}</React.Fragment>,
      );
    }
    parts.push(
      <mark
        key={`m-${idx}`}
        title={range.label ? `Evidence: ${range.label}` : 'Cited evidence'}
        className={
          range.isActive
            ? 'evidence-mark ring-1 ring-red-pen/70'
            : 'evidence-mark'
        }
      >
        {text.slice(range.start, range.end)}
      </mark>,
    );
    cursor = range.end;
  });

  if (cursor < text.length) {
    parts.push(<React.Fragment key="t-end">{text.slice(cursor)}</React.Fragment>);
  }

  return (
    <div className="answer-prose whitespace-pre-wrap text-ink">{parts}</div>
  );
}
