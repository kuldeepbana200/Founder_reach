import type { MatchAssessment } from './types';
import type { CSSProperties } from 'react';
import { safeExternalUrl } from './safeUrl';

type Props = {
  assessment?: MatchAssessment | null;
  rank: number;
  showProfileGaps?: boolean;
};

export default function MatchBreakdown({ assessment, rank, showProfileGaps = false }: Props) {
  if (!assessment) return null;

  return <section className="mt-3 rounded-xl bg-[#f4f7f2] p-3 text-sm">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <p className="font-semibold text-[#294f39]">Rank #{rank} · {assessment.categoryLabel}</p>
      <p className="font-semibold">{assessment.score}/100</p>
    </div>
    <div className="match-score-track" aria-label={`Match score ${assessment.score} out of 100`}>
      <span className="match-score-fill" style={{ '--match-score': `${assessment.score}%` } as CSSProperties}></span>
    </div>
    <p className="mt-1 text-xs text-[#647168]">
      Evidence coverage: {assessment.evidenceCoverage.availableDimensions}/{assessment.evidenceCoverage.totalDimensions} scoring dimensions have enough data to assess.
    </p>

    {assessment.score === 0
      ? <p className="mt-3 font-medium text-[#526158]">No evidence-based overlap found yet. You can still explore this founder&apos;s profile.</p>
      : assessment.topCommonalities.length > 0 && <div className="mt-3">
        <p className="text-xs font-semibold uppercase tracking-wide text-[#647168]">Top commonalities</p>
        <ul className="mt-1 list-disc space-y-1 pl-5 text-xs text-[#526158]">
          {assessment.topCommonalities.map((commonality) => <li key={commonality}>{commonality}</li>)}
        </ul>
      </div>}

    {showProfileGaps && assessment.candidateProfileGaps.length > 0 && <p className="mt-3 rounded-lg bg-white p-2 text-xs leading-5 text-[#526158]">
      Complete your profile&apos;s {assessment.candidateProfileGaps.join(', ')} to improve evidence-based matching.
    </p>}

    <details className="mt-3">
      <summary className="cursor-pointer text-xs font-semibold text-[#315b3e]">Score breakdown, evidence and missing information</summary>
      <div className="mt-3 space-y-3">
        {assessment.dimensions.map((dimension) => <div key={dimension.key} className="border-t border-[#dce5dc] pt-2">
          <div className="flex justify-between gap-3 text-xs">
            <span className="font-semibold">{dimension.label}</span>
            <span>{dimension.score}/{dimension.maximum}</span>
          </div>
          {dimension.supportingReasons.map((reason) => <p key={reason} className="mt-1 text-xs text-[#526158]">{reason}</p>)}
          {dimension.evidence.map((item, index) => {
            const url = item.sourceUrl ? safeExternalUrl(item.sourceUrl) : null;
            return <p key={`${item.sourceUrl || item.factType || dimension.key}-${index}`} className="mt-1 text-xs text-[#647168]">
              {item.factType ? `${item.factType.replaceAll('_', ' ')}: ` : ''}{item.value}
              {item.sourceType ? ` · ${item.sourceType.replaceAll('_', ' ')}` : ''}
              {url && <> · <a href={url} target="_blank" rel="noopener noreferrer" className="font-medium text-[#276444] underline">Evidence source ↗</a></>}
            </p>;
          })}
          {dimension.missingData.map((item) => <p key={item} className="mt-1 text-xs text-[#80612a]">Missing: {item}</p>)}
        </div>)}
        {assessment.missingData.length > 0 && <div className="border-t border-[#dce5dc] pt-2">
          <p className="text-xs font-semibold">Missing information</p>
          <ul className="mt-1 list-disc space-y-1 pl-5 text-xs text-[#80612a]">
            {assessment.missingData.map((item) => <li key={item}>{item}</li>)}
          </ul>
        </div>}
      </div>
    </details>
  </section>;
}
