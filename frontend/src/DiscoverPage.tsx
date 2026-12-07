import { useEffect, useMemo, useState } from 'react';
import type { CandidateProfile, DiscoveryCandidate } from './types';
import type { WorkspaceTab } from './WorkspacePage';
import MatchBreakdown from './MatchBreakdown';
import { safeExternalUrl } from './safeUrl';
import { apiFetch as fetch, readJson, userErrorMessage } from './api';

type Props = {
  onBack: () => void;
  onProfile: () => void;
  onWorkspace: (tab: WorkspaceTab, founderId?: string) => void;
};

type SortOption = 'BEST_MATCH' | 'FOUNDER_NAME' | 'COMPANY_NAME' | 'EMAIL_AVAILABILITY';

function normalized(value: string | null | undefined) {
  return (value ?? '').trim().toLocaleLowerCase();
}

function toggleValue(values: Set<string>, value: string) {
  const updated = new Set(values);
  if (updated.has(value)) updated.delete(value);
  else updated.add(value);
  return updated;
}

function hasAnyMatch(selected: Set<string>, candidates: string[]) {
  if (selected.size === 0) return true;
  const normalizedCandidates = candidates.map(normalized);
  return [...selected].some((value) => normalizedCandidates.includes(normalized(value)));
}

function emailPublicationStatus(status: string | null | undefined) {
  const normalizedStatus = (status ?? '').toUpperCase();
  if (!normalizedStatus || normalizedStatus.includes('NOT_FOUND')) return 'Email not found';
  if (normalizedStatus.includes('DELIVERABILITY') && normalizedStatus.includes('VERIFIED')) {
    return 'Deliverability verified';
  }
  if (normalizedStatus.includes('VERIFIED')) return 'Source status verified · deliverability unverified';
  if (normalizedStatus.includes('PUBLISHED') || normalizedStatus.includes('FOUND')) {
    return 'Published · deliverability unverified';
  }
  return `${normalizedStatus.replaceAll('_', ' ').toLowerCase()} · deliverability unverified`;
}

function FilterChoices({
  label, options, selected, onToggle,
}: {
  label: string;
  options: string[];
  selected: Set<string>;
  onToggle: (value: string) => void;
}) {
  if (options.length === 0) return null;
  return <fieldset className="min-w-40">
    <legend className="mb-1 text-xs font-semibold text-[#526158]">{label}</legend>
    <div className="max-h-32 space-y-1 overflow-y-auto rounded-lg border border-[#dfe6df] bg-white p-2">
      {options.map((option) => <label key={option} className="flex items-start gap-2 text-xs leading-5 text-[#526158]">
        <input type="checkbox" checked={selected.has(option)} onChange={() => onToggle(option)}
          className="mt-1 accent-[#245d42]" />
        <span>{option}</span>
      </label>)}
    </div>
  </fieldset>;
}

export default function DiscoverPage({ onBack, onProfile, onWorkspace }: Props) {
  const [profile, setProfile] = useState<CandidateProfile | null>(null);
  const [profileLoading, setProfileLoading] = useState(true);
  const [results, setResults] = useState<DiscoveryCandidate[]>([]);
  const [loading, setLoading] = useState(false);
  const [hasSearched, setHasSearched] = useState(false);
  const [savingFounderIds, setSavingFounderIds] = useState<Set<string>>(new Set());
  const [profileLoadError, setProfileLoadError] = useState('');
  const [error, setError] = useState('');
  const [searchText, setSearchText] = useState('');
  const [appliedSearch, setAppliedSearch] = useState('');
  const [selectedIndustries, setSelectedIndustries] = useState<Set<string>>(new Set());
  const [selectedExpertise, setSelectedExpertise] = useState<Set<string>>(new Set());
  const [selectedLocations, setSelectedLocations] = useState<Set<string>>(new Set());
  const [selectedRoles, setSelectedRoles] = useState<Set<string>>(new Set());
  const [emailAvailability, setEmailAvailability] = useState<'ALL' | 'USABLE' | 'UNUSABLE'>('ALL');
  const [sortBy, setSortBy] = useState<SortOption>('BEST_MATCH');

  useEffect(() => {
    let active = true;
    fetch('/api/profile', { credentials: 'include' })
      .then(async (response) => {
        if (response.status === 204) return null;
        const data: unknown = await readJson(response);
        if (!data || typeof data !== 'object' || Array.isArray(data)) {
          throw new Error('Profile lookup returned an invalid response.');
        }
        const savedProfile = data as CandidateProfile;
        return {
          ...savedProfile,
          interests: Array.isArray(savedProfile.interests) ? savedProfile.interests : [],
          preferredRoles: Array.isArray(savedProfile.preferredRoles) ? savedProfile.preferredRoles : [],
          skills: Array.isArray(savedProfile.skills) ? savedProfile.skills : [],
        };
      })
      .then((data) => { if (active) setProfile(data); })
      .catch((loadError: unknown) => {
        if (active) setProfileLoadError(userErrorMessage(loadError, 'Could not check your saved profile. Open your profile to verify it.'));
      })
      .finally(() => { if (active) setProfileLoading(false); });
    return () => { active = false; };
  }, []);

  async function searchMatches() {
    setHasSearched(true);
    setLoading(true);
    setError('');
    setResults([]);
    try {
      const response = await fetch('/api/discovery/matches', { credentials: 'include' });
      const payload = await readJson<DiscoveryCandidate[]>(response);
      if (!Array.isArray(payload)) throw new Error('Curated founder matching returned an invalid response.');
      setResults(payload);
    } catch (searchError) {
      setError(userErrorMessage(searchError, 'Curated founder matches could not be loaded.'));
    } finally {
      setLoading(false);
    }
  }

  const industryOptions = useMemo(() => [...new Set(results
    .map((candidate) => candidate.industry?.trim())
    .filter((industry): industry is string => Boolean(industry)))]
    .sort((left, right) => left.localeCompare(right)), [results]);
  const locationOptions = useMemo(() => [...new Set(results
    .map((candidate) => candidate.location?.trim())
    .filter((location): location is string => Boolean(location)))]
    .sort((left, right) => left.localeCompare(right)), [results]);
  const roleOptions = useMemo(() => [...new Set(results
    .map((candidate) => candidate.founderRole?.trim())
    .filter((role): role is string => Boolean(role)))]
    .sort((left, right) => left.localeCompare(right)), [results]);
  const expertiseOptions = useMemo(() => {
    const options = results.flatMap((candidate) => [
      ...(candidate.founderExpertise ?? []),
      ...candidate.matchReasons,
      ...(candidate.matchAssessment?.dimensions.flatMap((dimension) =>
        dimension.evidence.map((evidence) => evidence.value)) ?? []),
    ]).map((value) => value.trim()).filter(Boolean);
    return [...new Map(options.map((value) => [normalized(value), value])).values()]
      .sort((left, right) => left.localeCompare(right));
  }, [results]);

  const filteredResults = useMemo(() => {
    const query = normalized(appliedSearch);
    const selectedExpertiseValues = [...selectedExpertise].map(normalized);
    const matched = results.filter((candidate) => {
      const founderRole = candidate.founderRole ?? '';
      const searchable = [candidate.founderName, candidate.name, founderRole]
        .some((value) => normalized(value).includes(query));
      if (query && !searchable) return false;
      if (!hasAnyMatch(selectedIndustries, [candidate.industry])) return false;
      if (!hasAnyMatch(selectedLocations, [candidate.location])) return false;
      if (!hasAnyMatch(selectedRoles, [founderRole])) return false;
      const expertise = [
        ...(candidate.founderExpertise ?? []),
        ...candidate.matchReasons,
        ...(candidate.matchAssessment?.dimensions.flatMap((dimension) =>
          dimension.evidence.map((evidence) => evidence.value)) ?? []),
      ].map(normalized);
      if (selectedExpertiseValues.length > 0
          && !selectedExpertiseValues.some((selected) => expertise.some((available) =>
            available.includes(selected) || selected.includes(available)))) return false;
      if (emailAvailability === 'USABLE' && !candidate.hasUsableFounderEmail) return false;
      if (emailAvailability === 'UNUSABLE' && candidate.hasUsableFounderEmail) return false;
      return true;
    });

    return matched.map((candidate, originalIndex) => ({ candidate, originalIndex }))
      .sort((left, right) => {
        if (sortBy === 'FOUNDER_NAME') {
          return normalized(left.candidate.founderName).localeCompare(normalized(right.candidate.founderName))
            || left.originalIndex - right.originalIndex;
        }
        if (sortBy === 'COMPANY_NAME') {
          return normalized(left.candidate.name).localeCompare(normalized(right.candidate.name))
            || left.originalIndex - right.originalIndex;
        }
        if (sortBy === 'EMAIL_AVAILABILITY') {
          return Number(Boolean(right.candidate.hasUsableFounderEmail))
            - Number(Boolean(left.candidate.hasUsableFounderEmail))
            || left.originalIndex - right.originalIndex;
        }
        return (right.candidate.matchAssessment?.score ?? 0)
          - (left.candidate.matchAssessment?.score ?? 0)
          || left.originalIndex - right.originalIndex;
      }).map(({ candidate }) => candidate);
  }, [results, appliedSearch, selectedIndustries, selectedExpertise, selectedLocations,
    selectedRoles, emailAvailability, sortBy]);

  const activeFilterCount = selectedIndustries.size + selectedExpertise.size
    + selectedLocations.size + selectedRoles.size
    + Number(emailAvailability !== 'ALL') + Number(Boolean(appliedSearch));

  function clearFilters() {
    setSearchText('');
    setAppliedSearch('');
    setSelectedIndustries(new Set());
    setSelectedExpertise(new Set());
    setSelectedLocations(new Set());
    setSelectedRoles(new Set());
    setEmailAvailability('ALL');
  }

  async function saveFounder(founderId: string) {
    if (savingFounderIds.has(founderId)) return;
    setSavingFounderIds((current) => new Set(current).add(founderId));
    setError('');
    try {
      await readJson<void>(await fetch(`/api/candidates/${founderId}/saved`, {
        method: 'PUT',
        credentials: 'include',
      }));
      setResults((current) => current.map((candidate) => candidate.founderRecordId === founderId
        ? { ...candidate, savedByCurrentUser: true }
        : candidate));
    } catch (saveError) {
      setError(userErrorMessage(saveError, 'Could not save this founder.'));
    } finally {
      setSavingFounderIds((current) => {
        const updated = new Set(current);
        updated.delete(founderId);
        return updated;
      });
    }
  }

  return (
    <main className="min-h-screen bg-[#f4f5ef] px-5 py-8 text-[#17231e] md:px-8 md:py-10">
      <div className="mx-auto max-w-5xl">
        <div className="mb-6 flex flex-wrap items-center justify-between gap-3">
          <button className="text-sm font-semibold text-[#46705a]" onClick={onBack}>← Back to home</button>
          <button className="text-sm font-semibold text-[#46705a]" onClick={() => onWorkspace('database')}>
            My database & outreach →
          </button>
        </div>
        <section className="rounded-3xl border border-[#dce5dc] bg-white p-6 shadow-sm md:p-10">
          <p className="text-sm font-semibold uppercase tracking-[.16em] text-[#46705a]">Curated founder discovery</p>
          <h1 className="mt-3 text-3xl font-semibold tracking-tight">Find founders matched to your profile</h1>
          <p className="mt-3 max-w-3xl leading-7 text-[#647168]">
            Recommendations use only the shared curated founder cohort. Existing saved records remain available in your database.
          </p>

          <div className="mt-6 rounded-2xl bg-[#f4f7f2] p-5">
            <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div>
                <h2 className="font-semibold">Match my profile</h2>
                {profileLoading ? <p className="mt-1 text-sm text-[#718077]">Checking your saved profile…</p> : profile ? <>
                  <p className="mt-1 text-sm text-[#718077]">
                    Your saved profile is ready. Available matching dimensions use supported interests, skills, experience, education, and location evidence; preferred roles are not scored yet.
                  </p>
                  <div className="mt-3 flex flex-wrap gap-2">
                    {[...profile.interests, ...profile.preferredRoles, ...profile.skills].slice(0, 8)
                      .map((item) => <span key={item} className="rounded-full bg-white px-3 py-1 text-xs text-[#526158]">{item}</span>)}
                  </div>
                </> : profileLoadError
                  ? <p className="mt-1 text-sm text-[#718077]">{profileLoadError}</p>
                  : <p className="mt-1 text-sm text-[#718077]">No saved profile was found. Save your profile to enable matching.</p>}
              </div>
              {profileLoading ? <button disabled
                className="shrink-0 rounded-xl bg-[#245d42] px-5 py-3 font-semibold text-white opacity-60">
                Checking saved profile…
              </button> : profile ? <button onClick={searchMatches} disabled={loading}
                className="shrink-0 rounded-xl bg-[#245d42] px-5 py-3 font-semibold text-white disabled:opacity-60">
                {loading ? 'Finding curated matches…' : 'Find curated founders'}
              </button> : <button onClick={onProfile}
                className="shrink-0 rounded-xl bg-[#245d42] px-5 py-3 font-semibold text-white">
                {profileLoadError ? 'Open my profile' : 'Build my profile'}
              </button>}
            </div>
          </div>
          <p className="mt-3 text-xs leading-5 text-[#78857b]">
            Email availability is not required for a founder to appear in recommendations.
          </p>
          {(error || profileLoadError) && <p role="alert" className="mt-5 rounded-xl bg-red-50 p-4 text-sm text-red-800">{error || profileLoadError}</p>}
          {hasSearched && !loading && !error && <section aria-label="Founder search and filters" className="mt-6 space-y-4 rounded-2xl border border-[#e1e8e1] bg-[#f8faf7] p-4">
            <form className="flex flex-wrap gap-2" onSubmit={(event) => {
              event.preventDefault();
              setAppliedSearch(searchText.trim());
            }}>
              <label className="min-w-60 flex-1 text-xs font-semibold text-[#526158]">
                Search founder, company, or role
                <input value={searchText} onChange={(event) => setSearchText(event.target.value)}
                  placeholder="e.g. founder name, company, CTO"
                  className="form-input mt-1" />
              </label>
              <button type="submit" className="self-end rounded-lg bg-[#245d42] px-4 py-2.5 text-sm font-semibold text-white">
                Search
              </button>
              <label className="min-w-52 text-xs font-semibold text-[#526158]">
                Sort results
                <select value={sortBy} onChange={(event) => setSortBy(event.target.value as SortOption)}
                  className="form-input mt-1">
                  <option value="BEST_MATCH">Best match</option>
                  <option value="FOUNDER_NAME">Founder name (A–Z)</option>
                  <option value="COMPANY_NAME">Company name (A–Z)</option>
                  <option value="EMAIL_AVAILABILITY">Email availability</option>
                </select>
              </label>
            </form>
            <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
              <FilterChoices label="Industry / sector" options={industryOptions}
                selected={selectedIndustries}
                onToggle={(value) => setSelectedIndustries((current) => toggleValue(current, value))} />
              <FilterChoices label="Skills and expertise" options={expertiseOptions}
                selected={selectedExpertise}
                onToggle={(value) => setSelectedExpertise((current) => toggleValue(current, value))} />
              <FilterChoices label="Location" options={locationOptions}
                selected={selectedLocations}
                onToggle={(value) => setSelectedLocations((current) => toggleValue(current, value))} />
              <FilterChoices label="Founder role" options={roleOptions}
                selected={selectedRoles}
                onToggle={(value) => setSelectedRoles((current) => toggleValue(current, value))} />
              <label className="min-w-48 text-xs font-semibold text-[#526158]">
                Email availability
                <select value={emailAvailability}
                  onChange={(event) => setEmailAvailability(event.target.value as typeof emailAvailability)}
                  className="form-input mt-1">
                  <option value="ALL">All founders</option>
                  <option value="USABLE">Has usable, source-backed founder email</option>
                  <option value="UNUSABLE">No usable founder email</option>
                </select>
              </label>
            </div>
            <div className="flex flex-wrap items-center justify-between gap-2 text-sm text-[#526158]">
              <p>{filteredResults.length} of {results.length} founders · {activeFilterCount} active filter{activeFilterCount === 1 ? '' : 's'}</p>
              <button type="button" onClick={clearFilters}
                disabled={activeFilterCount === 0 && !searchText.trim()}
                className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">
                Clear filters
              </button>
            </div>
          </section>}
          {!loading && filteredResults.length === 0 && !error && <p className="mt-6 rounded-2xl bg-[#f4f7f2] p-5 text-sm leading-6 text-[#68766c]">
            {!hasSearched
              ? profileLoading
                ? 'Checking your saved profile…'
                : profile
                  ? 'Your saved profile is ready. Find curated founders to see evidence-based recommendations. Missing optional information only limits the matching dimensions it supports.'
                  : profileLoadError
                    ? 'Your saved profile could not be checked. Open your profile to verify it before searching.'
                    : 'No saved profile was found. Save your profile before searching for curated founders.'
              : results.length > 0
                ? 'No founders match this search and filter combination. Adjust or clear the active filters.'
                : 'No eligible curated founder records are currently available.'}
          </p>}

          <div className="mt-6 space-y-4">
            {filteredResults.map((candidate, index) => {
              const websiteUrl = safeExternalUrl(candidate.websiteUrl);
              const founderId = candidate.founderRecordId;
              return <article key={candidate.founderRecordId || candidate.entityId}
                className="rounded-2xl border border-[#e0e7e0] p-5">
                <div className="flex flex-col justify-between gap-4 sm:flex-row">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="text-lg font-semibold">{candidate.name}</h2>
                      {candidate.industry && <span className="rounded-full bg-[#e8f2e9] px-2.5 py-1 text-xs font-medium text-[#245d42]">{candidate.industry}</span>}
                    </div>
                    <p className="mt-1 text-sm text-[#5e6c63]">{candidate.description || 'No curated company description available.'}</p>
                    {candidate.location && <p className="mt-2 text-sm text-[#5e6c63]">
                      <span className="font-medium">Location:</span> {candidate.location}
                    </p>}
                    <p className="mt-3 text-sm">
                      <span className="font-medium">Founder:</span> {candidate.founderName || 'Founder information unavailable'}
                      {candidate.founderRole ? ` · ${candidate.founderRole}` : ''}
                    </p>
                    {candidate.founderDescription && <p className="mt-1 text-sm text-[#5e6c63]">{candidate.founderDescription}</p>}
                    <p className="mt-2 text-sm">
                      <span className="font-medium">Founder email:</span> {candidate.founderEmail || 'Email not found'}
                      {' · '}{candidate.founderEmail
                        ? emailPublicationStatus(candidate.founderEmailStatus)
                        : candidate.founderEmailStatus?.toUpperCase() === 'NOT_RESEARCHED'
                          ? 'No published email; not researched'
                          : 'Email not found'}
                    </p>
                    {candidate.founderEmail && !candidate.hasUsableFounderEmail
                      && <p className="mt-1 text-xs text-[#80612a]">This address is not currently usable for founder sending.</p>}
                    {candidate.founderEmailSourceUrl && safeExternalUrl(candidate.founderEmailSourceUrl)
                      && <a href={safeExternalUrl(candidate.founderEmailSourceUrl) ?? undefined}
                        target="_blank" rel="noopener noreferrer"
                        className="mt-1 inline-block break-all text-xs text-[#276444] underline">
                        Founder email source ↗
                      </a>}
                    <MatchBreakdown assessment={candidate.matchAssessment} rank={index + 1} showProfileGaps={index === 0} />
                    {websiteUrl && <a href={websiteUrl} target="_blank" rel="noopener noreferrer"
                      className="mt-3 inline-block text-sm font-medium text-[#276444]">Company website ↗</a>}
                  </div>
                  {founderId && <div className="sm:min-w-52 sm:text-right">
                    <div className="flex flex-col gap-2 sm:items-end">
                      <button type="button" disabled={candidate.savedByCurrentUser || savingFounderIds.has(founderId)}
                        onClick={() => void saveFounder(founderId)}
                        className="rounded-xl bg-[#245d42] px-4 py-2.5 text-sm font-semibold text-white disabled:opacity-60">
                        {candidate.savedByCurrentUser ? 'Saved' : savingFounderIds.has(founderId) ? 'Saving…' : 'Add to My Database'}
                      </button>
                      <button type="button"
                      onClick={() => onWorkspace('matches', founderId)}
                      className="rounded-xl border border-[#bdc9bf] px-4 py-2.5 text-sm font-semibold">
                      Open founder profile and evidence
                      </button>
                    </div>
                  </div>}
                </div>
              </article>;
            })}
          </div>
        </section>
      </div>
    </main>
  );
}
