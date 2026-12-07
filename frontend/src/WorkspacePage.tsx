import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import type {
  EmailDraft,
  FounderEmailBatch,
  FounderEmailSendResult,
  FounderMatch,
  FounderProfileFact,
  OutreachActivity,
  OutreachActivityRequest,
  OutreachActivityResponse,
  OutreachItem,
  ResumeAttachmentAvailability,
  SavedCandidate,
  TestInboxStatus,
} from './types';
import MatchBreakdown from './MatchBreakdown';
import { safeExternalUrl } from './safeUrl';
import { apiFetch as fetch, ApiError, readJson, userErrorMessage } from './api';

export type WorkspaceTab = 'matches' | 'database' | 'outreach' | 'drafts';
type Props = {
  onBack: () => void;
  onProfile: () => void;
  onDiscover: () => void;
  activeTab: WorkspaceTab;
  onTabChange: (tab: WorkspaceTab) => void;
  initialFounderId?: string;
};

const outreachStatusLabels: Record<string, string> = {
  SAVED: 'Saved',
  DRAFT_READY: 'Draft prepared',
  CONTACTED: 'Contacted',
  REPLIED: 'Response received',
  MEETING: 'Meeting scheduled',
  NOT_INTERESTED: 'Not interested',
  CLOSED: 'Closed',
};

const activityLabels: Record<string, string> = {
  DRAFT_PREPARED: 'Draft prepared',
  DRAFT_EDITED: 'Draft edited',
  EMAIL_REVIEWED: 'Email reviewed',
  TEST_EMAIL_SENT_TO_SELF: 'Test email submission to self',
  FOUNDER_EMAIL_SENT: 'Founder email submitted',
  TEST_REDIRECTED_DELIVERY: 'Test delivery redirected',
  CONTACTED_MANUALLY: 'Contacted manually',
  RESPONSE_RECEIVED: 'Response received',
  FOLLOW_UP_SCHEDULED: 'Follow-up scheduled',
  MEETING_SCHEDULED: 'Meeting scheduled',
  NOTE_ADDED: 'Note added',
  STATUS_CHANGED: 'Status changed',
  LEGACY_STATE_SNAPSHOT: 'Legacy state snapshot',
  OUTREACH_TRACKING_STARTED: 'Outreach tracking started',
};

function statusName(status: string) {
  if (status === 'RESEARCHING') return 'Researching (legacy)';
  return outreachStatusLabels[status] ?? status.replaceAll('_', ' ').toLowerCase();
}

function activityName(activityType: string) {
  return activityLabels[activityType] ?? activityType.replaceAll('_', ' ').toLowerCase();
}

function sendStateName(status: string) {
  if (status === 'SMTP_ACCEPTED') return 'SMTP accepted · delivery not confirmed';
  if (status === 'UNKNOWN') return 'Submission outcome unknown';
  if (status === 'FAILED') return 'Submission failed';
  if (status === 'SENDING') return 'Submission in progress';
  return status.replaceAll('_', ' ').toLowerCase();
}

function formatActivityDate(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'Date unavailable';
  const datePart = new Intl.DateTimeFormat(undefined, {
    day: 'numeric', month: 'long', year: 'numeric',
  }).format(date);
  const timePart = new Intl.DateTimeFormat(undefined, {
    hour: 'numeric', minute: '2-digit', timeZoneName: 'short',
  }).format(date);
  return `${datePart} · ${timePart}`;
}

function formatCalendarDate(value: string) {
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!parts) return 'Date unavailable';
  const date = new Date(Number(parts[1]), Number(parts[2]) - 1, Number(parts[3]));
  if (Number.isNaN(date.getTime())) return 'Date unavailable';
  return new Intl.DateTimeFormat(undefined, {
    day: 'numeric', month: 'long', year: 'numeric',
  }).format(date);
}

function humanizeEmbeddedDates(value: string) {
  return value
    .replace(/\b\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})\b/g,
      (timestamp) => formatActivityDate(timestamp))
    .replace(/\b\d{4}-\d{2}-\d{2}\b/g, (date) => formatCalendarDate(date));
}

function activityDetails(activity: OutreachActivity) {
  let details = activity.details?.trim() ?? '';
  if (!details) return '';
  if (activity.activityType === 'MEETING_SCHEDULED' && !activity.scheduledFor) {
    const notesMarker = '. Preparation notes: ';
    const notesStart = details.indexOf(notesMarker);
    if (notesStart >= 0) details = details.slice(notesStart + notesMarker.length);
    else if (details.startsWith('Meeting scheduled for ')) return '';
  }
  if (activity.activityType === 'MEETING_SCHEDULED') {
    return `Preparation notes: ${humanizeEmbeddedDates(details)}`;
  }
  return humanizeEmbeddedDates(details);
}

function canDeleteActivity(activity: OutreachActivity) {
  return [
    'EMAIL_REVIEWED',
    'CONTACTED_MANUALLY',
    'RESPONSE_RECEIVED',
    'FOLLOW_UP_SCHEDULED',
    'MEETING_SCHEDULED',
    'NOTE_ADDED',
  ].includes(activity.activityType);
}

type EditableOutreachActivityType = Extract<OutreachActivity['activityType'],
  'CONTACTED_MANUALLY' | 'RESPONSE_RECEIVED' | 'FOLLOW_UP_SCHEDULED'
  | 'MEETING_SCHEDULED' | 'NOTE_ADDED'>;

function canEditActivity(activity: OutreachActivity):
  activity is OutreachActivity & { activityType: EditableOutreachActivityType } {
  return ['CONTACTED_MANUALLY', 'RESPONSE_RECEIVED', 'FOLLOW_UP_SCHEDULED',
    'MEETING_SCHEDULED', 'NOTE_ADDED'].includes(activity.activityType);
}

function localDateString(date = new Date()) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

function localDateTimeString(date = new Date()) {
  const offset = date.getTimezoneOffset() * 60000;
  return new Date(date.getTime() - offset).toISOString().slice(0, 16);
}

function dateTimeLocalToIso(value: string) {
  return value ? new Date(value).toISOString() : undefined;
}

function isoToDateTimeLocal(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}

function followUpLabel(value: string) {
  const today = localDateString();
  const formatted = formatCalendarDate(value);
  if (value < today) {
    const due = new Date(`${value}T00:00:00`);
    const startOfToday = new Date(`${today}T00:00:00`);
    const days = Math.round((startOfToday.getTime() - due.getTime()) / 86400000);
    return `Overdue by ${days} day${days === 1 ? '' : 's'} · ${formatted}`;
  }
  if (value === today) return `Due today · ${formatted}`;
  return `Upcoming · ${formatted}`;
}

function followUpUrgency(value: string) {
  const today = localDateString();
  if (value < today) return 'overdue';
  if (value === today) return 'today';
  return 'upcoming';
}

function emailPublicationStatus(status: string | null | undefined) {
  const normalized = (status ?? '').toUpperCase();
  if (!normalized || normalized.includes('NOT_FOUND')) return 'Email not found';
  if (normalized.includes('DELIVERABILITY') && normalized.includes('VERIFIED')) return 'Deliverability verified';
  if (normalized.includes('VERIFIED')) return 'Source status verified · deliverability unverified';
  if (normalized.includes('PUBLISHED') || normalized.includes('FOUND')) return 'Published · deliverability unverified';
  if (normalized.includes('NOT_RESEARCHED')) return 'Published · deliverability unverified';
  return `${normalized.replaceAll('_', ' ').toLowerCase()} · deliverability unverified`;
}

function emailPublicationLabel(email: string | null | undefined, status: string | null | undefined) {
  return email ? emailPublicationStatus(status) : 'Email not found';
}

const evidenceLabels: Record<string, string> = {
  fact_type: 'Fact type',
  fact_value: 'Evidence',
  supporting_excerpt: 'Excerpt',
  source_title: 'Source',
  source_publisher: 'Publisher',
  verification_status: 'Review status',
  accessed_date: 'Checked',
  review_notes: 'Review note',
  notes: 'Notes',
  evidence_note: 'Evidence note',
  contact_type: 'Contact type',
  discovery_source: 'Discovery source',
  verification_method: 'Verification method',
  email_evidence_note: 'Email evidence',
  deliverability_status: 'Deliverability',
  contact_review_flags: 'Review flags',
  title: 'Source',
  publisher: 'Publisher',
  source_type: 'Source type',
  source_identity_review_status: 'Identity source review',
  source_review_status: 'Source review',
  database_identity_status: 'Identity status',
  profile_review_status: 'Profile review',
  record_status: 'Record status',
  verification_grade: 'Evidence grade',
  founder_name: 'Founder',
  founder_role: 'Founder role',
  company_name: 'Company',
};

function evidenceDetails(note: string | null | undefined): Array<[string, string]> {
  if (!note?.trim()) return [];
  try {
    const parsed: unknown = JSON.parse(note);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return [['Evidence', note]];

    return Object.entries(parsed as Record<string, unknown>)
      .filter(([key, value]) => Object.prototype.hasOwnProperty.call(evidenceLabels, key)
        && value !== null && value !== '')
      .map(([key, value]) => {
        const text = Array.isArray(value)
          ? value.filter((item): item is string => typeof item === 'string').join(', ')
          : typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean'
            ? String(value)
            : '';
        return [evidenceLabels[key], text] as [string, string];
      })
      .filter(([, value]) => Boolean(value))
      .slice(0, 5);
  } catch {
    return [['Evidence', note]];
  }
}

function sourceKindLabel(sourceKind: string) {
  return sourceKind.replaceAll('_', ' ').toLowerCase()
    .replace(/\b\w/g, (letter) => letter.toUpperCase());
}

const profileFactGroups = [
  { title: 'Education', factTypes: ['education'] },
  { title: 'Previous employers', factTypes: ['previous_employer'] },
  { title: 'Previous roles', factTypes: ['previous_role'] },
  { title: 'Professional expertise', factTypes: ['expertise'] },
  { title: 'Professional interests', factTypes: ['professional_interest', 'professional_interests'] },
  { title: 'Professional focus', factTypes: ['professional_focus'] },
  { title: 'Previous companies founded', factTypes: ['previous_company_founded'] },
  { title: 'Professional background', factTypes: ['professional_background'] },
  { title: 'Founder context', factTypes: ['co_founder', 'founding_context', 'company_founder_identity'] },
];

function FounderProfileEvidence({ facts }: { facts: FounderProfileFact[] }) {
  const knownFactTypes = new Set(profileFactGroups.flatMap((group) => group.factTypes));
  const extraFacts = facts.filter((fact) => !knownFactTypes.has(fact.factType));

  function renderFacts(groupFacts: FounderProfileFact[]) {
    if (groupFacts.length === 0) {
      return <p className="mt-1 text-xs text-[#718077]">Not available in current sources.</p>;
    }
    return <ul className="mt-1 space-y-2">{groupFacts.map((fact) => {
      const sourceUrl = safeExternalUrl(fact.sourceUrl);
      return <li key={fact.sourceRecordId} className="rounded-lg bg-white p-3">
        <p className="text-sm leading-6">{fact.value}</p>
        {sourceUrl
          ? <a href={sourceUrl} target="_blank" rel="noopener noreferrer"
            className="mt-1 inline-block break-all text-xs font-medium text-[#276444] underline">
            Evidence · {fact.sourceType} ↗
          </a>
          : <p className="mt-1 text-xs text-[#718077]">Evidence URL unavailable · {fact.sourceType}</p>}
      </li>;
    })}</ul>;
  }

  return <section className="rounded-xl border border-[#e3e9e3] p-4">
    <h3 className="text-sm font-semibold">Founder profile evidence</h3>
    <div className="mt-3 grid min-w-0 gap-3 sm:grid-cols-2">
      {profileFactGroups.map((group) => {
        const groupFacts = facts.filter((fact) => group.factTypes.includes(fact.factType));
        return <div key={group.title} className="min-w-0">
          <h4 className="text-xs font-semibold text-[#526158]">{group.title}</h4>
          {renderFacts(groupFacts)}
        </div>;
      })}
      {extraFacts.length > 0 && <div className="min-w-0">
        <h4 className="text-xs font-semibold text-[#526158]">Other sourced facts</h4>
        {renderFacts(extraFacts)}
      </div>}
    </div>
  </section>;
}

export default function WorkspacePage({
  onBack, onProfile, onDiscover, activeTab, onTabChange, initialFounderId,
}: Props) {
  const tab = activeTab;
  const workspacePanelRef = useRef<HTMLDivElement>(null);
  const previousTabRef = useRef(tab);

  useLayoutEffect(() => {
    if (previousTabRef.current === tab) return;
    previousTabRef.current = tab;
    const panel = workspacePanelRef.current;
    if (!panel || typeof panel.animate !== 'function'
      || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const animation = panel.animate(
      [
        { opacity: 0, transform: 'translate3d(0, 10px, 0)' },
        { opacity: 1, transform: 'translate3d(0, 0, 0)' },
      ],
      { duration: 520, easing: 'cubic-bezier(.22, 1, .36, 1)' },
    );
    return () => animation.cancel();
  }, [tab]);

  function selectTab(nextTab: WorkspaceTab) {
    onTabChange(nextTab);
  }

  const [requestedFounderId, setRequestedFounderId] = useState(initialFounderId ?? '');
  const [focusOutreachFounderId, setFocusOutreachFounderId] = useState('');
  const [scrollToFounderDetails, setScrollToFounderDetails] = useState(false);
  const [matches, setMatches] = useState<FounderMatch[]>([]);
  const [candidates, setCandidates] = useState<SavedCandidate[]>([]);
  const [outreach, setOutreach] = useState<OutreachItem[]>([]);
  const [emailDrafts, setEmailDrafts] = useState<EmailDraft[]>([]);
  const [selectedDraftIds, setSelectedDraftIds] = useState<Set<string>>(new Set());
  const [batchSend, setBatchSend] = useState<FounderEmailBatch | null>(null);
  const [batchSendError, setBatchSendError] = useState('');
  const [batchSendBusy, setBatchSendBusy] = useState(false);
  const [sendingDraftIds, setSendingDraftIds] = useState<Set<string>>(new Set());
  const [generatingDraftFounderIds, setGeneratingDraftFounderIds] = useState<Set<string>>(new Set());
  const [draftsLoading, setDraftsLoading] = useState(false);
  const [outreachStatusLoaded, setOutreachStatusLoaded] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [savingFounderIds, setSavingFounderIds] = useState<Set<string>>(new Set());
  const [addingOutreachIds, setAddingOutreachIds] = useState<Set<string>>(new Set());
  const [removingFounderIds, setRemovingFounderIds] = useState<Set<string>>(new Set());
  const [selectedFounderId, setSelectedFounderId] = useState('');
  const [openedDraftId, setOpenedDraftId] = useState('');
  const [detailLoadVersion, setDetailLoadVersion] = useState(0);
  const [detail, setDetail] = useState<SavedCandidate | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [notice, setNotice] = useState('');
  const [draft, setDraft] = useState<EmailDraft | null>(null);
  const [draftLoading, setDraftLoading] = useState(false);
  const [draftBusy, setDraftBusy] = useState(false);
  const [draftError, setDraftError] = useState('');
  const [draftFieldErrors, setDraftFieldErrors] = useState<Record<string, string>>({});
  const [resumeAvailable, setResumeAvailable] = useState(false);
  const [resumeAvailabilityMessage, setResumeAvailabilityMessage] = useState('');
  const [attachResume, setAttachResume] = useState(false);
  const [testInboxConfigured, setTestInboxConfigured] = useState(false);
  const [testInboxChecked, setTestInboxChecked] = useState(false);
  const [testInboxError, setTestInboxError] = useState('');
  const [deletingDraftIds, setDeletingDraftIds] = useState<Set<string>>(new Set());
  const founderDetailsRef = useRef<HTMLElement | null>(null);
  const requestedDraftIdRef = useRef('');
  const savedDraftSnapshotRef = useRef<{ id: string; subject: string; body: string } | null>(null);

  useEffect(() => {
    fetch('/api/resumes/attachment-availability')
      .then(readJson<ResumeAttachmentAvailability>)
      .then((availability) => {
        setResumeAvailable(availability.available);
        setResumeAvailabilityMessage(availability.message ?? '');
        if (!availability.available) setAttachResume(false);
      })
      .catch((resumeError) => {
        setResumeAvailable(false);
        setAttachResume(false);
        setResumeAvailabilityMessage(userErrorMessage(
          resumeError,
          'Could not verify whether a saved resume file is available for attachment.',
        ));
      });
  }, []);

  useEffect(() => {
    fetch('/api/drafts/send-configuration')
      .then(readJson<TestInboxStatus>)
      .then((status) => {
        setTestInboxConfigured(status.configured);
        setTestInboxError(status.message ?? '');
      })
      .catch((configurationError) => {
        setTestInboxConfigured(false);
        setTestInboxError(userErrorMessage(
          configurationError,
          'The test inbox configuration could not be verified. Sending is disabled.',
        ));
      })
      .finally(() => setTestInboxChecked(true));
  }, []);

  async function loadTab(which: WorkspaceTab) {
    setLoading(true);
    setError('');
    try {
      if (which === 'matches') {
        const loadedMatches = await readJson<FounderMatch[]>(await fetch('/api/matches'));
        setMatches(loadedMatches);
        if (requestedFounderId) {
          setRequestedFounderId('');
          requestedDraftIdRef.current = '';
          setSelectedFounderId(requestedFounderId);
          setScrollToFounderDetails(true);
        }
      }
      if (which === 'database') {
        const loadedCandidates = await readJson<SavedCandidate[]>(await fetch('/api/candidates'));
        setCandidates(loadedCandidates);
        try {
          setOutreach(await readJson<OutreachItem[]>(await fetch('/api/outreach')));
          setOutreachStatusLoaded(true);
        } catch (refreshError) {
          setOutreachStatusLoaded(false);
            setError(`My Database loaded, but Outreach Tracker status could not be refreshed. ${userErrorMessage(refreshError, 'Try again.')}`);
        }
        if (requestedFounderId) {
          setRequestedFounderId('');
          requestedDraftIdRef.current = '';
          const matchingCandidate = loadedCandidates.find((candidate) =>
            candidate.founderId === requestedFounderId);
          if (matchingCandidate) {
            setSelectedFounderId(matchingCandidate.founderId);
            setScrollToFounderDetails(true);
          } else {
            setSelectedFounderId('');
            setError('The requested founder record was not found in your database or is not accessible to this account.');
          }
        }
      }
      if (which === 'outreach') {
        setOutreach(await readJson<OutreachItem[]>(await fetch('/api/outreach')));
        setOutreachStatusLoaded(true);
      }
      if (which === 'drafts') {
        setDraftsLoading(true);
        const [loadedDrafts, savedCandidates] = await Promise.all([
          readJson<EmailDraft[]>(await fetch('/api/drafts')),
          readJson<SavedCandidate[]>(await fetch('/api/candidates')),
        ]);
        setEmailDrafts(loadedDrafts);
        setCandidates(savedCandidates);
      }
    } catch (loadError) {
      setError(userErrorMessage(loadError, 'Could not load this workspace section.'));
    } finally {
      setLoading(false);
      if (which === 'drafts') setDraftsLoading(false);
    }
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
      setMatches((current) => current.map((match) => match.founderId === founderId
        ? { ...match, savedByCurrentUser: true }
        : match));
      setNotice('Founder added to My Database.');
      try {
        setCandidates(await readJson<SavedCandidate[]>(await fetch('/api/candidates')));
      } catch (refreshError) {
        setError(`Founder was saved, but My Database could not be refreshed. ${userErrorMessage(refreshError, 'Reload the tab to see it.')}`);
      }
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

  async function removeSavedFounder(founderId: string) {
    if (removingFounderIds.has(founderId)) return;
    setRemovingFounderIds((current) => new Set(current).add(founderId));
    setError('');
    try {
      await readJson<void>(await fetch(`/api/candidates/${founderId}/saved`, {
        method: 'DELETE',
        credentials: 'include',
      }));
      setCandidates((current) => current.filter((candidate) => candidate.founderId !== founderId));
      setMatches((current) => current.map((match) => match.founderId === founderId
        ? { ...match, savedByCurrentUser: false }
        : match));
      setDetail((current) => current?.founderId === founderId
        ? { ...current, savedByCurrentUser: false }
        : current);
      setNotice('Founder removed from My Database. The shared founder profile remains available.');
    } catch (removeError) {
      setError(userErrorMessage(removeError, 'Could not remove this founder.'));
    } finally {
      setRemovingFounderIds((current) => {
        const updated = new Set(current);
        updated.delete(founderId);
        return updated;
      });
    }
  }

  async function addFounderToOutreach(founderId: string) {
    if (addingOutreachIds.has(founderId)) return;
    setAddingOutreachIds((current) => new Set(current).add(founderId));
    setError('');
    try {
      const tracked = await readJson<OutreachItem>(await fetch(`/api/outreach/${founderId}`, {
        method: 'POST',
        credentials: 'include',
      }));
      setOutreach((current) => current.some((item) => item.founderId === founderId)
        ? current.map((item) => item.founderId === founderId ? tracked : item)
        : [...current, tracked]);
      setOutreachStatusLoaded(true);
      setNotice(`${tracked.founderName} added to Outreach Tracker.`);
    } catch (addError) {
      setError(userErrorMessage(addError, 'Could not add this founder to Outreach Tracker.'));
    } finally {
      setAddingOutreachIds((current) => {
        const updated = new Set(current);
        updated.delete(founderId);
        return updated;
      });
    }
  }

  function openOutreachEntry(founderId: string) {
    setFocusOutreachFounderId(founderId);
    selectTab('outreach');
  }

  useEffect(() => { void loadTab(tab); }, [tab]);

  useEffect(() => {
    if (tab !== 'outreach' || !focusOutreachFounderId || loading) return;
    const entry = document.getElementById(`outreach-${focusOutreachFounderId}`);
    if (entry) {
      entry.scrollIntoView({ behavior: 'smooth', block: 'center' });
      setFocusOutreachFounderId('');
    }
  }, [tab, focusOutreachFounderId, loading, outreach]);

  useEffect(() => {
    if (!scrollToFounderDetails) return;
    founderDetailsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    setScrollToFounderDetails(false);
  }, [scrollToFounderDetails]);

  useEffect(() => {
    if (!selectedFounderId) {
      setDetail(null);
      setDraft(null);
      savedDraftSnapshotRef.current = null;
      return;
    }
    let active = true;
    setDetailLoading(true);
    setDraftLoading(true);
    setDraft(null);
    savedDraftSnapshotRef.current = null;
    setDraftError('');
    setDraftFieldErrors({});
    const draftId = requestedDraftIdRef.current;
    requestedDraftIdRef.current = '';
    Promise.all([
      fetch(`/api/candidates/${selectedFounderId}`).then(readJson<SavedCandidate>),
      fetch(draftId ? `/api/drafts/${draftId}` : `/api/drafts/by-founder/${selectedFounderId}`)
        .then((response) => response.status === 204 ? null : readJson<EmailDraft>(response)),
    ]).then(([candidate, savedDraft]) => {
      if (!active) return;
      setDetail(candidate);
      setDraft(savedDraft);
      savedDraftSnapshotRef.current = savedDraft
        ? { id: savedDraft.id, subject: savedDraft.subject, body: savedDraft.body }
        : null;
      setError('');
    }).catch((loadError) => {
      if (active) setError(userErrorMessage(loadError, 'Could not open this founder.'));
    }).finally(() => {
      if (active) { setDetailLoading(false); setDraftLoading(false); }
    });
    return () => { active = false; };
  }, [selectedFounderId, detailLoadVersion]);

  async function generateDraft() {
    if (!selectedFounderId) return;
    setDraftBusy(true);
    setDraftError('');
    setDraftFieldErrors({});
    try {
      const path = draft?.id
        ? `/api/drafts/${draft.id}/regenerate`
        : `/api/drafts/founder/${selectedFounderId}/generate`;
      const updated = await readJson<EmailDraft>(await fetch(path, { method: 'POST' }));
      setDraft(updated);
      savedDraftSnapshotRef.current = { id: updated.id, subject: updated.subject, body: updated.body };
      setEmailDrafts((current) => current.map((item) => item.id === updated.id ? updated : item));
      setNotice(draft?.id
        ? 'Draft regenerated. Review and save the updated content before sending.'
        : 'Template-generated draft created. Check every sentence and edit it before using it.');
      await loadTab('outreach');
    } catch (draftError) {
      setDraftError(userErrorMessage(draftError, 'Could not generate this draft.'));
    } finally {
      setDraftBusy(false);
    }
  }

  async function generateDraftForSavedCandidate(candidate: SavedCandidate) {
    if (candidate.recordStatus === 'REJECTED') return;
    const existingDraft = emailDrafts.find((item) => item.founderId === candidate.founderId);
    if (existingDraft) {
      openDraft(existingDraft);
      return;
    }
    if (generatingDraftFounderIds.has(candidate.founderId)) return;
    setGeneratingDraftFounderIds((current) => new Set(current).add(candidate.founderId));
    setError('');
    try {
      const generated = await readJson<EmailDraft>(await fetch(
        `/api/drafts/founder/${candidate.founderId}/generate`,
        { method: 'POST' },
      ));
      setEmailDrafts((current) => current.some((item) => item.founderId === candidate.founderId)
        ? current.map((item) => item.founderId === candidate.founderId ? generated : item)
        : [generated, ...current]);
      setNotice('Template-generated draft created. Check every sentence and edit it before using it.');
      try {
        setOutreach(await readJson<OutreachItem[]>(await fetch('/api/outreach')));
        setOutreachStatusLoaded(true);
      } catch (refreshError) {
        setOutreachStatusLoaded(false);
        setError(`Draft created, but Outreach Tracker could not be refreshed. ${userErrorMessage(refreshError, 'Try again.')}`);
      }
    } catch (generateError) {
      setError(userErrorMessage(generateError, 'Could not generate this draft.'));
    } finally {
      setGeneratingDraftFounderIds((current) => {
        const updated = new Set(current);
        updated.delete(candidate.founderId);
        return updated;
      });
    }
  }

  async function saveDraft(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selectedFounderId || !draft) return;
    setDraftBusy(true);
    setDraftError('');
    setDraftFieldErrors({});
    try {
      const updated = await readJson<EmailDraft>(await fetch(`/api/drafts/${draft.id}`, {
        method: 'PUT', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ subject: draft.subject, body: draft.body }),
      }));
      setDraft(updated);
      savedDraftSnapshotRef.current = { id: updated.id, subject: updated.subject, body: updated.body };
      setEmailDrafts((current) => current.map((item) => item.id === updated.id ? updated : item));
      setNotice('Your draft edits are saved.');
      try {
        setOutreach(await readJson<OutreachItem[]>(await fetch('/api/outreach')));
        setOutreachStatusLoaded(true);
      } catch (refreshError) {
        setOutreachStatusLoaded(false);
        setError(`Draft edits were saved, but Outreach Tracker could not be refreshed. ${userErrorMessage(refreshError, 'Try again.')}`);
      }
    } catch (draftError) {
      setDraftError(userErrorMessage(draftError, 'Could not save draft edits.'));
      setDraftFieldErrors(draftError instanceof ApiError ? draftError.fieldErrors : {});
    } finally {
      setDraftBusy(false);
    }
  }

  async function recordOutreachActivity(founderId: string, request: OutreachActivityRequest) {
    const result = await readJson<OutreachActivityResponse>(await fetch(
      `/api/outreach/${founderId}/activities`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(request),
      },
    ));
    setOutreach((current) => {
      const exists = current.some((item) => item.founderId === founderId);
      return exists
        ? current.map((item) => item.founderId === founderId ? result.outreach : item)
        : [...current, result.outreach];
    });
    setOutreachStatusLoaded(true);
    setNotice(`${activityName(result.activity.activityType)} recorded.`);
    return result;
  }

  async function updateOutreachActivity(founderId: string, activityId: string,
                                       request: OutreachActivityRequest) {
    const result = await readJson<OutreachActivityResponse>(await fetch(
      `/api/outreach/${founderId}/activities/${activityId}`,
      {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(request),
      },
    ));
    setOutreach((current) => current.map((item) => item.founderId === founderId
      ? result.outreach : item));
    setNotice(`${activityName(result.activity.activityType)} updated.`);
    return result;
  }

  async function completeOutreachActivity(founderId: string, activityId: string) {
    const result = await readJson<OutreachActivityResponse>(await fetch(
      `/api/outreach/${founderId}/activities/${activityId}/complete`,
      { method: 'POST' },
    ));
    setOutreach((current) => current.map((item) => item.founderId === founderId
      ? result.outreach : item));
    setNotice(`${activityName(result.activity.activityType)} marked complete.`);
    return result;
  }

  async function clearOutreachNextAction(item: OutreachItem) {
    const updated = await readJson<OutreachItem>(await fetch(`/api/outreach/${item.founderId}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        status: item.status,
        nextAction: '',
        followUpDate: null,
        notes: item.notes ?? '',
      }),
    }));
    setOutreach((current) => current.map((row) => row.founderId === item.founderId ? updated : row));
    setNotice('Next action cleared.');
  }

  async function updateOutreachNextAction(item: OutreachItem, nextAction: string, followUpDate: string | null) {
    const updated = await readJson<OutreachItem>(await fetch(`/api/outreach/${item.founderId}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        status: item.status,
        nextAction,
        followUpDate,
        notes: item.notes ?? '',
      }),
    }));
    setOutreach((current) => current.map((row) => row.founderId === item.founderId ? updated : row));
    setNotice('Next action updated.');
    return updated;
  }

  async function markDraftReviewed() {
    if (!draft) return;
    if (hasUnsavedDraftEdits()) {
      setDraftError('Save your draft edits before recording the review.');
      return;
    }
    setDraftBusy(true);
    setDraftError('');
    try {
      setDraft(await readJson<EmailDraft>(await fetch(`/api/drafts/${draft.id}/approve`, { method: 'POST' })));
      setNotice('Draft review recorded.');
    } catch (reviewError) {
      setDraftError(userErrorMessage(reviewError, 'Could not record the review.'));
    } finally {
      setDraftBusy(false);
    }
  }

  async function deleteEmailDraft(target: EmailDraft) {
    if (!window.confirm(`Delete the saved draft for ${target.founderName} at ${target.companyName}? Founder, outreach, and email history records will remain.`)) return;
    setDeletingDraftIds((current) => new Set(current).add(target.id));
    setDraftError('');
    setBatchSendError('');
    try {
      await readJson<void>(await fetch(`/api/drafts/${target.id}`, { method: 'DELETE' }));
      setEmailDrafts((current) => current.filter((item) => item.id !== target.id));
      setSelectedDraftIds((current) => {
        const next = new Set(current);
        next.delete(target.id);
        return next;
      });
      if (draft?.id === target.id) {
        setDraft(null);
        savedDraftSnapshotRef.current = null;
      }
      if (openedDraftId === target.id) setOpenedDraftId('');
      setNotice('Saved draft deleted. Founder, outreach, and email history records were preserved.');
    } catch (deleteError) {
      const message = userErrorMessage(deleteError, 'The draft could not be deleted.');
      setDraftError(message);
      setBatchSendError(message);
    } finally {
      setDeletingDraftIds((current) => {
        const next = new Set(current);
        next.delete(target.id);
        return next;
      });
    }
  }

  async function sendFounderDraft(target: EmailDraft) {
    if (!testInboxConfigured) {
      setDraftError(testInboxError || 'The test inbox configuration could not be verified. Sending is disabled.');
      return;
    }
    if (draft?.id === target.id && hasUnsavedDraftEdits()) {
      setDraftError('Save your draft edits before sending this draft.');
      return;
    }
    const confirmation = target.sendRequiresConfirmation
      ? `A previous redirected submission for ${target.founderName} was accepted or unknown. Explicitly confirm a new test-inbox delivery?`
      : `Send this email via FounderReach to the configured test inbox? The intended founder recipient is ${target.founderEmail || 'not recorded'}.${attachResume ? '\nAttach the saved resume.' : ''}`;
    if (!window.confirm(confirmation)) return;
    setSendingDraftIds((current) => new Set(current).add(target.id));
    setDraftError('');
    setBatchSendError('');
    try {
      const result = await readJson<FounderEmailSendResult>(await fetch(`/api/drafts/${target.id}/send`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          createNewAttempt: target.sendRequiresConfirmation,
          attachResume,
        }),
      }));
      const updatedDraft: EmailDraft = {
        ...target,
        sendRequiresConfirmation: ['SMTP_ACCEPTED', 'UNKNOWN', 'SENDING'].includes(result.status),
        lastSendStatus: result.status,
        lastSendRecipient: result.recipientEmail,
        lastSendStartedAt: result.submittedAt,
        lastSendCompletedAt: result.submittedAt,
      };
      setDraft((current) => current?.id === target.id ? updatedDraft : current);
      setEmailDrafts((current) => current.map((item) => item.id === target.id ? updatedDraft : item));
      if (result.status === 'SMTP_ACCEPTED') {
        setNotice(`SMTP accepted a test/redirected submission to ${result.recipientEmail}. The founder was not contacted; final delivery is not confirmed.`);
        try {
          setOutreach(await readJson<OutreachItem[]>(await fetch('/api/outreach')));
          setOutreachStatusLoaded(true);
        } catch {
          setNotice(`SMTP accepted a test/redirected submission to ${result.recipientEmail}. The founder was not contacted; outreach status could not be refreshed.`);
        }
      } else {
        setDraftError(result.message);
        setBatchSendError(result.message);
      }
    } catch (sendError) {
      const message = userErrorMessage(sendError, 'The founder email could not be submitted.');
      const safeMessage = sendError instanceof ApiError && sendError.code === 'NETWORK_ERROR'
        ? `${message} The submission outcome may be unknown; check the draft status before trying again.`
        : message;
      setDraftError(safeMessage);
      setBatchSendError(safeMessage);
    } finally {
      setSendingDraftIds((current) => {
        const updated = new Set(current);
        updated.delete(target.id);
        return updated;
      });
    }
  }

  async function startFounderEmailBatch() {
    if (!testInboxConfigured) {
      setBatchSendError(testInboxError || 'The test inbox configuration could not be verified. Sending is disabled.');
      return;
    }
    const selected = emailDrafts.filter((item) => selectedDraftIds.has(item.id));
    if (selected.length === 0 || batchSendBusy) return;
    if (draft && selected.some((item) => item.id === draft.id) && hasUnsavedDraftEdits()) {
      setBatchSendError('Save your draft edits before including it in a bulk send.');
      return;
    }
    const eligible = selected.filter((item) => item.subject.trim() && item.body.trim());
    const eligibleFounderCount = new Set(eligible.map((item) => item.founderId)).size;
    const recipientSummary = eligible.slice(0, 8)
      .map((item) => `${item.founderName} — intended: ${item.founderEmail || 'not recorded'}`).join('\n');
    const moreRecipients = eligible.length > 8 ? `\n…and ${eligible.length - 8} more.` : '';
    const confirmed = window.confirm(
      `Submit ${eligibleFounderCount} test email(s) from ${selected.length} selected draft(s)?\n\n`
      + `Every message is redirected to the configured test inbox; founder addresses are not used for delivery.${attachResume ? '\nThe saved resume will be attached to each message.' : ''}\n\n`
      + `${recipientSummary}${moreRecipients}\n\nSMTP acceptance is not confirmed delivery.`,
    );
    if (!confirmed) return;

    setBatchSendBusy(true);
    setBatchSendError('');
    try {
      const batch = await readJson<FounderEmailBatch>(await fetch('/api/drafts/send-batch', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          draftIds: selected.map((item) => item.id),
          createNewAttempts: selected.some((item) => item.sendRequiresConfirmation),
          attachResume,
        }),
      }));
      setBatchSend(batch);
      setSelectedDraftIds(new Set());
    } catch (sendError) {
      setBatchSendError(userErrorMessage(sendError, 'The email batch could not be started.'));
    } finally {
      setBatchSendBusy(false);
    }
  }

  useEffect(() => {
    if (!batchSend || batchSend.status !== 'RUNNING') return;
    let active = true;
    const timer = window.setTimeout(async () => {
      try {
        const latest = await readJson<FounderEmailBatch>(await fetch(
          `/api/drafts/send-batch/${batchSend.batchId}`,
        ));
        if (!active) return;
        setBatchSend(latest);
        setBatchSendError('');
        if (latest.status === 'COMPLETED') {
          try {
            setEmailDrafts(await readJson<EmailDraft[]>(await fetch('/api/drafts')));
          } catch (refreshError) {
            setBatchSendError(`Batch results are complete, but draft statuses could not be refreshed. ${userErrorMessage(refreshError, 'Reload drafts to refresh.')}`);
          }
        }
      } catch (pollError) {
        if (active) setBatchSendError(userErrorMessage(pollError, 'Batch progress could not be refreshed.'));
      }
    }, 750);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [batchSend]);

  const selectedMatch = matches.find((match) => match.founderId === selectedFounderId);
  const visibleRows = tab === 'matches' ? matches : tab === 'database' ? candidates : [];
  function hasUnsavedDraftEdits() {
    const savedSnapshot = savedDraftSnapshotRef.current;
    return Boolean(draft && savedSnapshot?.id === draft.id
      && (draft.subject !== savedSnapshot.subject || draft.body !== savedSnapshot.body));
  }

  function selectFounder(founderId: string) {
    if (draft && hasUnsavedDraftEdits() && draft.founderId !== founderId) {
      if (!window.confirm(
        `Discard unsaved edits to the draft for ${draft.founderName} at ${draft.companyName}?`,
      )) return;
    }
    requestedDraftIdRef.current = '';
    setOpenedDraftId('');
    setSelectedFounderId(founderId);
  }

  function openDraft(target: EmailDraft) {
    if (draft && hasUnsavedDraftEdits() && draft.id !== target.id) {
      if (!window.confirm(
        `Discard unsaved edits to the draft for ${draft.founderName} at ${draft.companyName}?`,
      )) return;
    }
    setOpenedDraftId(target.id);
    if (draft?.id === target.id) {
      selectTab('drafts');
      return;
    }
    requestedDraftIdRef.current = target.id;
    setDetail(null);
    setDraft(null);
    setDetailLoading(true);
    setDraftLoading(true);
    setDraftError('');
    savedDraftSnapshotRef.current = null;
    setSelectedFounderId(target.founderId);
    setDetailLoadVersion((version) => version + 1);
    selectTab('drafts');
  }

  const openedDraftSummary = emailDrafts.find((item) => item.id === openedDraftId);
  const openedDraftHeading = draft && draft.id === openedDraftId
    ? `${draft.founderName} · ${draft.companyName}`
    : openedDraftSummary
      ? `${openedDraftSummary.founderName} · ${openedDraftSummary.companyName}`
      : 'Loading selected draft';

  return (
    <main className="app-page min-h-screen px-5 py-8 text-[#17231e] md:px-8 md:py-10">
      <div className="mx-auto max-w-7xl">
        <button className="mb-6 text-sm font-semibold text-[#46705a]" onClick={onBack}>← Back to home</button>
        <section className="rounded-3xl border border-[#dce5dc] bg-white p-6 shadow-sm md:p-9">
          <div className="flex flex-wrap items-end justify-between gap-4">
            <div><p className="text-sm font-semibold uppercase tracking-[.16em] text-[#46705a]">Your founder workspace</p><h1 className="mt-2 text-3xl font-semibold tracking-tight">Review, match, and follow up</h1><p className="mt-2 max-w-2xl text-sm leading-6 text-[#647168]">Review sourced founder profiles, prepare grounded drafts, and choose when to submit individual or bulk emails to source-backed founder addresses.</p></div>
            <button onClick={onProfile} className="rounded-xl border border-[#bdc9bf] px-4 py-2.5 text-sm font-semibold">Edit profile</button>
          </div>

          <div className="mt-7 flex flex-wrap gap-2 border-b border-[#e5ebe5] pb-4" role="tablist" aria-label="Founder workspace">
            {([['matches', 'Ranked matches'], ['database', `My database (${candidates.length})`], ['drafts', `Email drafts (${emailDrafts.length})`], ['outreach', `Outreach tracker (${outreach.length})`]] as [WorkspaceTab, string][]).map(([value, label]) => <button key={value} role="tab" aria-selected={tab === value} onClick={() => selectTab(value)} className={`workspace-tab-trigger rounded-xl px-4 py-2.5 text-sm font-semibold ${tab === value ? 'bg-[#245d42] text-white' : 'border border-[#d4ded5] text-[#526158]'}`}>{label}</button>)}
          </div>

          {notice && <div role="status" className="mt-5 flex items-start justify-between gap-4 rounded-xl bg-[#edf6ee] p-3 text-sm text-[#315b3e]"><span>{notice}</span><button onClick={() => setNotice('')} aria-label="Dismiss message">×</button></div>}
          {error && <p role="alert" className="mt-5 rounded-xl bg-red-50 p-4 text-sm text-red-800">{error}</p>}

          <div ref={workspacePanelRef} className="workspace-tab-panel" data-workspace-tab={tab}>
          {tab === 'drafts' ? <>
            <DraftsPanel
              drafts={emailDrafts}
              candidates={candidates}
              generatingDraftFounderIds={generatingDraftFounderIds}
              loading={draftsLoading || loading}
              selectedDraftIds={selectedDraftIds}
              onToggleDraft={(draftId) => setSelectedDraftIds((current) => {
                const next = new Set(current);
                if (next.has(draftId)) next.delete(draftId);
                else next.add(draftId);
                return next;
              })}
              onToggleAll={() => setSelectedDraftIds((current) => current.size === emailDrafts.length
                ? new Set()
                : new Set(emailDrafts.map((item) => item.id)))}
              onSendSelected={() => void startFounderEmailBatch()}
              onOpenDraft={openDraft}
              onGenerateDraft={(candidate) => void generateDraftForSavedCandidate(candidate)}
              onSendDraft={(target) => void sendFounderDraft(target)}
              onDeleteDraft={(target) => void deleteEmailDraft(target)}
              deletingDraftIds={deletingDraftIds}
              resumeAvailable={resumeAvailable}
              resumeAvailabilityMessage={resumeAvailabilityMessage}
              attachResume={attachResume}
              setAttachResume={setAttachResume}
              testInboxConfigured={testInboxConfigured}
              testInboxChecked={testInboxChecked}
              testInboxError={testInboxError}
              sendingDraftIds={sendingDraftIds}
              sendingBatch={batchSendBusy || batchSend?.status === 'RUNNING'}
              batch={batchSend}
              error={batchSendError}
              onDiscover={onDiscover}
            />
            {openedDraftId && <section className="mt-6 rounded-2xl border border-[#e0e7e0] bg-[#fbfcfa] p-5"
              aria-label="Saved email draft editor">
              <p className="text-xs font-semibold uppercase tracking-wide text-[#46705a]">Editing saved draft</p>
              <h2 className="mt-1 text-lg font-semibold">{openedDraftHeading}</h2>
              {detailLoading ? <p className="py-8 text-center text-sm text-[#718077]">Loading founder details…</p>
                : detail ? <FounderDetails
                  candidate={detail}
                  match={selectedMatch}
                  draft={draft}
                  setDraft={(nextDraft) => { setDraft(nextDraft); setDraftFieldErrors({}); }}
                  draftLoading={draftLoading}
                  draftBusy={draftBusy}
                  draftError={draftError}
                  draftFieldErrors={draftFieldErrors}
                  onGenerate={generateDraft}
                  onSaveDraft={saveDraft}
                  onMarkDraftReviewed={markDraftReviewed}
                  onSendDraft={() => { if (draft) void sendFounderDraft(draft); }}
                  sendingDraft={draft ? sendingDraftIds.has(draft.id) : false}
                  resumeAvailable={resumeAvailable}
                  resumeAvailabilityMessage={resumeAvailabilityMessage}
                  attachResume={attachResume}
                  setAttachResume={setAttachResume}
                  testInboxConfigured={testInboxConfigured}
                  testInboxChecked={testInboxChecked}
                  testInboxError={testInboxError}
                  showOutreachControl={false}
                  isInOutreach={outreach.some((item) => item.founderId === detail.founderId)}
                  addingToOutreach={addingOutreachIds.has(detail.founderId)}
                  onAddToOutreach={() => void addFounderToOutreach(detail.founderId)}
                  onOpenOutreach={() => openOutreachEntry(detail.founderId)}
                />
                  : <p className="py-8 text-sm text-[#718077]">Founder record is unavailable.</p>}
            </section>}
          </> : tab === 'outreach' ? <section className="mt-6">
            <div className="mb-4 rounded-xl bg-[#f4f7f2] p-4 text-sm leading-6 text-[#647168]">Track email submissions and any follow-up actions here. SMTP acceptance is recorded separately from confirmed delivery.</div>
            {loading ? <p className="py-8 text-center text-sm text-[#718077]">Loading outreach…</p> : outreach.length === 0 ? <EmptyState title="No outreach to track yet" body="Add a saved founder to Outreach Tracker, then generate a draft when you are ready." action="Find founders" onClick={onDiscover} /> : <div className="space-y-3">{outreach.map((item) => <OutreachCard key={item.founderId} item={item} onActivity={(request) => recordOutreachActivity(item.founderId, request)} onUpdateActivity={(activityId, request) => updateOutreachActivity(item.founderId, activityId, request)} onCompleteActivity={(activityId) => completeOutreachActivity(item.founderId, activityId)} onOutreachChanged={(updated) => {
              setOutreach((current) => current.map((row) => row.founderId === updated.founderId ? updated : row));
            }} onActivitiesChanged={(activities) => {
              const latestActivity = [...activities].sort((a, b) =>
                Date.parse(b.recordedAt) - Date.parse(a.recordedAt))[0] ?? null;
              setOutreach((current) => current.map((row) => row.founderId === item.founderId
                ? { ...row, latestActivity }
                : row));
            }} onClearNextAction={() => clearOutreachNextAction(item)} onUpdateNextAction={(nextAction, date) => updateOutreachNextAction(item, nextAction, date)} onDelete={async () => {
              await readJson<void>(await fetch(`/api/outreach/${item.founderId}`, { method: 'DELETE' }));
              setOutreach((current) => current.filter((row) => row.founderId !== item.founderId));
              setOutreachStatusLoaded(true);
              setNotice('Outreach tracking record deleted.');
            }} onOpen={() => {
              setRequestedFounderId(item.founderId);
              selectTab('database');
            }} />)}</div>}
          </section> : <div className="mt-6 grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(380px,.95fr)]">
            <section aria-label={tab === 'matches' ? 'Ranked matches' : 'Saved startup database'} className="min-w-0">
              {tab === 'matches' && <p className="mb-4 text-xs leading-5 text-[#78857b]">Scores use supported industry and interest alignment (30), founder expertise (30), relevant experience (20), education (10), and known headquarters location (10). Preferred roles are not scored. Missing evidence earns no points; scores are not hiring probabilities.</p>}
              {loading ? <p className="py-10 text-center text-sm text-[#718077]">Loading {tab === 'matches' ? 'matches' : 'saved candidates'}…</p> : visibleRows.length === 0 ? <EmptyState title={tab === 'matches' ? 'No eligible curated founders available' : 'Your database is empty'} body={tab === 'matches' ? 'No shared curated founder currently passes the identity and source safety checks.' : 'Saved founder records and their evidence will appear here. Use Discover to review curated recommendations.'} action="Discover founders" onClick={onDiscover} /> : <div className="space-y-3">{visibleRows.map((candidate, index) => {
                const match = tab === 'matches' ? candidate as FounderMatch : null;
                const databaseCandidate = tab === 'database' ? candidate as SavedCandidate : null;
                const rowIsSaved = match?.savedByCurrentUser ?? databaseCandidate?.savedByCurrentUser ?? false;
                return <article key={candidate.founderId} className={`rounded-2xl border p-4 transition hover:border-[#9bb6a0] ${selectedFounderId === candidate.founderId ? 'border-[#548162] bg-[#f4f8f3]' : 'border-[#e0e7e0]'}`}>
                  <button type="button" onClick={() => selectFounder(candidate.founderId)}
                    className="block w-full text-left">
                    <div className="flex items-start justify-between gap-3"><div><h2 className="font-semibold">{candidate.companyName}</h2><p className="mt-1 text-sm text-[#5e6c63]">{candidate.founderName}{candidate.founderRole ? ` · ${candidate.founderRole}` : ''}</p>{databaseCandidate?.identityStatus === 'NEEDS_REVIEW' && <p className="mt-1 text-xs text-[#80612a]">Founder identity needs source review</p>}<p className="mt-2 text-xs text-[#718077]">{candidate.industry || candidate.companyDescription || 'Industry not listed'}{candidate.location ? ` · HQ: ${candidate.location}` : ''}</p></div>
                      <div className="shrink-0 text-right"><span className={`rounded-full px-2.5 py-1 text-xs font-semibold ${candidate.recordStatus === 'VERIFIED' ? 'bg-[#e8f2e9] text-[#245d42]' : 'bg-[#fbf1da] text-[#80612a]'}`}>{candidate.recordStatus === 'VERIFIED' ? 'Verified' : 'Needs review'}</span></div>
                    </div>
                  </button>
                  {match && <MatchBreakdown assessment={match.matchAssessment} rank={index + 1} showProfileGaps={index === 0} />}
                  {match && <div className="mt-3 flex justify-end">
                    <button type="button" disabled={rowIsSaved || savingFounderIds.has(candidate.founderId)}
                      onClick={() => void saveFounder(candidate.founderId)}
                      className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-60">
                      {rowIsSaved ? 'Saved' : savingFounderIds.has(candidate.founderId) ? 'Saving…' : 'Add to My Database'}
                    </button>
                  </div>}
                  {databaseCandidate?.savedByCurrentUser && <div className="mt-3 flex justify-end">
                    <button type="button" disabled={removingFounderIds.has(candidate.founderId)}
                      onClick={() => void removeSavedFounder(candidate.founderId)}
                      className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-60">
                      {removingFounderIds.has(candidate.founderId) ? 'Removing…' : 'Remove from My Database'}
                    </button>
                  </div>}
                </article>;
              })}</div>}
            </section>

            <section ref={founderDetailsRef} aria-label="Founder details" className="min-h-96 min-w-0 rounded-2xl border border-[#e0e7e0] bg-[#fbfcfa] p-5">
              {!selectedFounderId ? (
                <div className="flex min-h-80 flex-col items-center justify-center text-center">
                  <span className="text-3xl">↗</span>
                  <h2 className="mt-3 font-semibold">Choose a founder to review</h2>
                  <p className="mt-1 max-w-xs text-sm leading-6 text-[#718077]">
                    You’ll see their available background, match breakdown, sources, and editable draft options here.
                  </p>
                </div>
              ) : detailLoading ? (
                <p className="py-12 text-center text-sm text-[#718077]">Loading founder details…</p>
              ) : detail ? (
                <FounderDetails
                  candidate={detail}
                  match={selectedMatch}
                  draft={draft}
                  setDraft={(nextDraft) => { setDraft(nextDraft); setDraftFieldErrors({}); }}
                  draftLoading={draftLoading}
                  draftBusy={draftBusy}
                  draftError={draftError}
                  draftFieldErrors={draftFieldErrors}
                  onGenerate={generateDraft}
                  onSaveDraft={saveDraft}
                  onMarkDraftReviewed={markDraftReviewed}
                  onSendDraft={() => { if (draft) void sendFounderDraft(draft); }}
                  sendingDraft={draft ? sendingDraftIds.has(draft.id) : false}
                  resumeAvailable={resumeAvailable}
                  resumeAvailabilityMessage={resumeAvailabilityMessage}
                  attachResume={attachResume}
                  setAttachResume={setAttachResume}
                  testInboxConfigured={testInboxConfigured}
                  testInboxChecked={testInboxChecked}
                  testInboxError={testInboxError}
                  showOutreachControl={tab === 'database' && outreachStatusLoaded}
                  isInOutreach={outreach.some((item) => item.founderId === detail.founderId)}
                  addingToOutreach={addingOutreachIds.has(detail.founderId)}
                  onAddToOutreach={() => void addFounderToOutreach(detail.founderId)}
                  onOpenOutreach={() => openOutreachEntry(detail.founderId)}
                />
              ) : (
                <p className="text-sm text-[#718077]">Founder record is unavailable.</p>
              )}
            </section>
          </div>}
          </div>
        </section>
      </div>
    </main>
  );
}

function EmptyState({ title, body, action, onClick }: { title: string; body: string; action: string; onClick: () => void }) {
  return <div className="rounded-2xl bg-[#f4f7f2] p-7 text-center"><h2 className="font-semibold">{title}</h2><p className="mx-auto mt-2 max-w-md text-sm leading-6 text-[#718077]">{body}</p><button onClick={onClick} className="mt-4 rounded-xl bg-[#245d42] px-4 py-2.5 text-sm font-semibold text-white">{action}</button></div>;
}

function DraftsPanel({
  drafts, candidates, generatingDraftFounderIds, loading, selectedDraftIds,
  onToggleDraft, onToggleAll, onSendSelected, onOpenDraft, onGenerateDraft,
  onSendDraft, onDeleteDraft, deletingDraftIds,
  resumeAvailable, resumeAvailabilityMessage, attachResume, setAttachResume,
  testInboxConfigured, testInboxChecked, testInboxError,
  sendingDraftIds, sendingBatch, batch, error,
  onDiscover,
}: {
  drafts: EmailDraft[];
  candidates: SavedCandidate[];
  generatingDraftFounderIds: Set<string>;
  loading: boolean;
  selectedDraftIds: Set<string>;
  onToggleDraft: (draftId: string) => void;
  onToggleAll: () => void;
  onSendSelected: () => void;
  onOpenDraft: (draft: EmailDraft) => void;
  onGenerateDraft: (candidate: SavedCandidate) => void;
  onSendDraft: (draft: EmailDraft) => void;
  onDeleteDraft: (draft: EmailDraft) => void;
  deletingDraftIds: Set<string>;
  resumeAvailable: boolean;
  resumeAvailabilityMessage: string;
  attachResume: boolean;
  setAttachResume: (value: boolean) => void;
  testInboxConfigured: boolean;
  testInboxChecked: boolean;
  testInboxError: string;
  sendingDraftIds: Set<string>;
  sendingBatch: boolean;
  batch: FounderEmailBatch | null;
  error: string;
  onDiscover: () => void;
}) {
  const allSelected = drafts.length > 0 && selectedDraftIds.size === drafts.length;
  const progress = batch && batch.total > 0 ? Math.round((batch.processed / batch.total) * 100) : 0;
  const candidatesWithoutDrafts = candidates.filter((candidate) =>
    !drafts.some((draft) => draft.founderId === candidate.founderId));
  return <section className="mt-6 space-y-5">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 className="text-lg font-semibold">Saved email drafts</h2>
        <p className="mt-1 text-sm text-[#647168]">Send one draft at a time or submit selected drafts as separate test emails. Every message is redirected to the configured test inbox.</p>
        <label className="mt-2 flex items-center gap-2 text-xs font-medium">
          <input type="checkbox" checked={attachResume} disabled={!resumeAvailable}
            onChange={(event) => setAttachResume(event.target.checked)} />
          Attach my saved resume to selected sends
        </label>
        {!resumeAvailable && <p className="mt-1 text-xs text-[#80612a]">
          {resumeAvailabilityMessage || 'No uploaded resume file is available for this account.'}
        </p>}
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-sm text-[#526158]">{selectedDraftIds.size} selected</span>
        <button type="button" onClick={onToggleAll} disabled={drafts.length === 0 || sendingBatch}
          className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">
          {allSelected ? 'Clear selection' : 'Select all'}
        </button>
        <button type="button" onClick={onSendSelected}
          disabled={selectedDraftIds.size === 0 || sendingBatch || !testInboxConfigured}
          className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">
          {sendingBatch ? 'Sending selected…' : `Send selected (${selectedDraftIds.size})`}
        </button>
      </div>
    </div>
    {!testInboxConfigured && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-800">
      {testInboxChecked
        ? testInboxError || 'The test inbox is not configured. Sending is blocked.'
        : 'Checking the configured test inbox. Sending is disabled until it is verified.'}
    </p>}
    {error && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-800">{error}</p>}
    {batch && <section aria-label="Bulk email progress" className="rounded-xl border border-[#dce5dc] bg-[#f8faf7] p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Bulk send {batch.status === 'RUNNING' ? 'in progress' : 'results'}</h3>
        <span className="text-xs text-[#647168]">{batch.processed} of {batch.total} processed</span>
      </div>
      <progress className="mt-3 h-2 w-full accent-[#245d42]" max={100} value={progress} aria-label="Bulk email progress" />
      <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-xs text-[#526158]">
        <span>SMTP accepted: {batch.successful}</span><span>Failed: {batch.failed}</span>
        <span>Skipped: {batch.skipped}</span><span>Unknown: {batch.unknown}</span>
        <span>Not attempted: {batch.notAttempted}</span>
      </div>
      <ul className="mt-3 space-y-2">{batch.results.map((result) => <li key={result.draftId}
        className="rounded-lg bg-white p-3 text-xs leading-5">
        <div className="flex flex-wrap justify-between gap-2">
          <strong>{result.founderName} · {result.companyName}</strong>
          <span className={result.status === 'SMTP_ACCEPTED' ? 'font-semibold text-[#245d42]' : result.status === 'FAILED' || result.status === 'UNKNOWN' ? 'font-semibold text-red-800' : 'font-semibold text-[#80612a]'}>
            {result.status.replaceAll('_', ' ')}
          </span>
        </div>
        {result.recipientEmail && <p className="break-all text-[#526158]">To: {result.recipientEmail}</p>}
        <p className="text-[#647168]">{result.message}</p>
        {result.status === 'SMTP_ACCEPTED' && <p className="text-[#647168]">SMTP acceptance is not confirmed delivery.</p>}
      </li>)}</ul>
    </section>}
    {loading ? <p className="py-8 text-center text-sm text-[#718077]">Loading saved drafts…</p>
      : drafts.length === 0 ? <EmptyState title="No saved drafts yet" body="Generate a draft from one of your saved companies below. It will appear here for editing and individual or bulk sending." action="Discover founders" onClick={onDiscover} />
        : <div className="space-y-3">{drafts.map((draft) => <article key={draft.id} className="rounded-xl border border-[#e0e7e0] bg-white p-4">
          <div className="flex flex-wrap items-start gap-3">
            <input type="checkbox" aria-label={`Select draft for ${draft.founderName} at ${draft.companyName}`}
              checked={selectedDraftIds.has(draft.id)} onChange={() => onToggleDraft(draft.id)}
              disabled={sendingBatch} className="mt-1 h-4 w-4 accent-[#245d42]" />
            <div className="min-w-0 flex-1">
              <h3 className="font-semibold">{draft.founderName} · {draft.companyName}</h3>
              <p className="mt-1 break-all text-sm text-[#526158]">Founder recipient: {draft.founderEmail || 'No published founder email available.'}</p>
              <p className="mt-1 text-xs text-[#718077]">
                {draft.sendable ? emailPublicationLabel(draft.founderEmail, draft.founderEmailStatus) : draft.sendabilityMessage}
                {draft.sendRequiresConfirmation ? ' · a new submission requires confirmation' : ''}
              </p>
              {draft.legacyCampaignDraftId && <p className="mt-1 text-xs text-[#718077]">Imported from legacy campaign draft{draft.legacyCampaignName ? ` · ${draft.legacyCampaignName}` : ''}.</p>}
              <p className="mt-2 line-clamp-2 text-sm text-[#647168]"><strong>{draft.subject}</strong> · {draft.body}</p>
              {draft.lastSendStatus && <p className="mt-2 text-xs text-[#526158]">
                Last attempt: {draft.lastSendStatus.replaceAll('_', ' ').toLowerCase()}
                {draft.lastSendRecipient ? ` · to ${draft.lastSendRecipient}` : ''}
                {draft.lastSendStatus === 'SMTP_ACCEPTED' ? ' · final delivery not confirmed' : ''}
              </p>}
            </div>
            <div className="flex shrink-0 flex-wrap gap-2">
              <button type="button" onClick={() => onOpenDraft(draft)}
                className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold">Open draft</button>
              <button type="button"
                disabled={!testInboxConfigured || sendingBatch || sendingDraftIds.has(draft.id)}
                onClick={() => onSendDraft(draft)}
                className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">
                {sendingDraftIds.has(draft.id) ? 'Submitting…' : 'Send to test inbox'}
              </button>
              <button type="button" disabled={deletingDraftIds.has(draft.id) || sendingDraftIds.has(draft.id) || sendingBatch}
                onClick={() => onDeleteDraft(draft)}
                className="rounded-lg border border-red-300 px-3 py-2 text-xs font-semibold text-red-800 disabled:opacity-50">
                {deletingDraftIds.has(draft.id) ? 'Deleting…' : 'Delete draft'}
              </button>
            </div>
          </div>
        </article>)}</div>}
    <section aria-label="Saved companies without drafts" className="space-y-3">
      <div>
        <h3 className="text-lg font-semibold">Saved companies without drafts</h3>
        <p className="mt-1 text-sm text-[#647168]">Companies in My Database are listed here. Generate a draft when you are ready; existing drafts are shown above.</p>
      </div>
      {loading ? <p className="py-4 text-center text-sm text-[#718077]">Loading saved companies…</p>
        : candidates.length === 0
          ? <EmptyState title="No companies saved yet" body="Add founders to My Database before generating drafts from this section." action="Discover founders" onClick={onDiscover} />
          : candidatesWithoutDrafts.length === 0
            ? <p className="rounded-xl bg-[#f4f7f2] p-4 text-sm text-[#647168]">Every company in My Database already has a draft above.</p>
            : <div className="space-y-3">{candidatesWithoutDrafts.map((candidate) => {
              const isGenerating = generatingDraftFounderIds.has(candidate.founderId);
              return <article key={candidate.founderId}
                className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[#e0e7e0] bg-white p-4">
                <div>
                  <h4 className="font-semibold">{candidate.companyName}</h4>
                  <p className="mt-1 text-sm text-[#526158]">{candidate.founderName}{candidate.founderRole ? ` · ${candidate.founderRole}` : ''}</p>
                  {candidate.recordStatus === 'REJECTED' && <p className="mt-1 text-xs text-[#80612a]">Rejected records cannot generate drafts.</p>}
                </div>
                <button type="button" disabled={candidate.recordStatus === 'REJECTED' || isGenerating}
                  onClick={() => onGenerateDraft(candidate)}
                  className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">
                  {isGenerating ? 'Generating…' : 'Generate draft'}
                </button>
              </article>;
            })}</div>}
    </section>
  </section>;
}

function FounderDetails({
  candidate, match,
  draft, setDraft, draftLoading, draftBusy, draftError, draftFieldErrors,
  onGenerate, onSaveDraft, onMarkDraftReviewed, onSendDraft, sendingDraft,
  resumeAvailable, resumeAvailabilityMessage, attachResume, setAttachResume,
  testInboxConfigured, testInboxChecked, testInboxError,
  showOutreachControl, isInOutreach, addingToOutreach, onAddToOutreach, onOpenOutreach,
}: {
  candidate: SavedCandidate; match?: FounderMatch; draft: EmailDraft | null;
  setDraft: (draft: EmailDraft) => void; draftLoading: boolean; draftBusy: boolean;
  draftError: string; draftFieldErrors: Record<string, string>;
  onGenerate: () => void; onSaveDraft: (event: FormEvent<HTMLFormElement>) => void;
  onMarkDraftReviewed: () => void;
  onSendDraft: () => void; sendingDraft: boolean;
  resumeAvailable: boolean;
  resumeAvailabilityMessage: string;
  attachResume: boolean;
  setAttachResume: (value: boolean) => void;
  testInboxConfigured: boolean;
  testInboxChecked: boolean;
  testInboxError: string;
  showOutreachControl: boolean;
  isInOutreach: boolean;
  addingToOutreach: boolean;
  onAddToOutreach: () => void;
  onOpenOutreach: () => void;
}) {
  const companyWebsiteUrl = safeExternalUrl(candidate.websiteUrl);
  const founderProfileUrl = safeExternalUrl(candidate.founderProfileUrl);
  const founderEmailSourceUrl = safeExternalUrl(candidate.emailSource);
  const hasCompanyContact = candidate.contacts.some((contact) => contact.ownerType === 'COMPANY');
  return <div className="min-w-0 space-y-5 [overflow-wrap:anywhere]">
    <div className="flex flex-wrap items-start justify-between gap-3">
      <div><p className="text-xs font-semibold uppercase tracking-wide text-[#46705a]">Founder profile</p><h2 className="mt-1 text-xl font-semibold">{candidate.founderName}</h2><p className="mt-1 text-sm text-[#5e6c63]">{candidate.founderRole || 'Founder'} at {candidate.companyName}</p></div>
      <span className={`rounded-full px-2.5 py-1 text-xs font-semibold ${candidate.recordStatus === 'VERIFIED' ? 'bg-[#e8f2e9] text-[#245d42]' : candidate.recordStatus === 'REJECTED' ? 'bg-red-100 text-red-800' : 'bg-[#fbf1da] text-[#80612a]'}`}>{statusName(candidate.recordStatus)}</span>
    </div>
    {showOutreachControl && <div className="flex flex-wrap items-center gap-2 rounded-xl bg-[#f4f7f2] p-3">
      {isInOutreach
        ? <>
          <span className="rounded-full bg-[#e8f2e9] px-2.5 py-1 text-xs font-semibold text-[#245d42]">In Outreach</span>
          <button type="button" onClick={onOpenOutreach} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold">Open tracker entry</button>
        </>
        : <button type="button" disabled={addingToOutreach} onClick={onAddToOutreach} className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">
          {addingToOutreach ? 'Adding…' : 'Add to Outreach'}
        </button>}
    </div>}
    {match && <div className="rounded-xl bg-[#edf6ee] p-3">
      <p className="text-sm font-semibold text-[#245d42]">Profile fit: {match.score}/100</p>
      <div className="mt-3 grid grid-cols-2 gap-2 text-xs text-[#526158] sm:grid-cols-4">
        <span>Industry/interests: <strong>{match.industryScore ?? 0}/40</strong></span>
        <span>Skills: <strong>{match.skillScore ?? 0}/30</strong></span>
        <span>Target role: <strong>{match.roleScore ?? 0}/20</strong></span>
        <span>Location: <strong>{match.locationScore ?? 0}/10</strong></span>
      </div>
      <ul className="mt-2 list-disc space-y-1 pl-5 text-xs leading-5 text-[#526158]">{match.reasons.map((reason) => <li key={reason}>{reason}</li>)}</ul>
    </div>}
    <div className="space-y-2 text-sm">
      <p><span className="font-medium">Company:</span> {candidate.companyName}</p>
      {candidate.companyDomain && <p><span className="font-medium">Domain:</span> {candidate.companyDomain}</p>}
      <p><span className="font-medium">Founder identity review:</span> {(candidate.identityStatus || 'MANUAL_UNREVIEWED').replaceAll('_', ' ').toLowerCase()}</p>
      {candidate.sourceReviewStatus && <p><span className="font-medium">Curated source review:</span> {candidate.sourceReviewStatus.replaceAll('_', ' ').toLowerCase()}</p>}
      {candidate.curatedSeed && <p className="rounded-lg bg-[#f4f7f2] p-3 text-xs leading-5 text-[#526158]">Curated dataset record. Its source-attribution status is kept separately and does not by itself mark the founder verified.</p>}
      <p><span className="font-medium">Industry:</span> {candidate.industry || 'Not available in current sources.'}</p>
      <p><span className="font-medium">Location / country:</span> {candidate.location || 'Not available in current sources.'}</p>
      <p className="leading-6"><span className="font-medium">Company description:</span> {candidate.companyDescription || 'Not available in current sources.'}</p>
      <p className="leading-6"><span className="font-medium">Founder role / attribution:</span> {candidate.founderRole || 'Not available in current sources.'}</p>
      {candidate.founderDescription && <p className="leading-6"><span className="font-medium">Founder description:</span> {candidate.founderDescription}</p>}
      <p><span className="font-medium">Founder-specific professional email:</span> {candidate.founderEmail || 'Email not found'}</p>
      <p><span className="font-medium">Publication status:</span> {emailPublicationLabel(candidate.founderEmail, candidate.emailStatus)}{candidate.founderEmail && candidate.emailVerifiedAt ? ` · source status updated ${candidate.emailVerifiedAt.slice(0, 10)}` : ''}</p>
      {candidate.founderEmail && candidate.emailSource && (founderEmailSourceUrl
        ? <p><span className="font-medium">Email source:</span> <a href={founderEmailSourceUrl} target="_blank" rel="noopener noreferrer" className="break-all text-[#276444] underline">{candidate.emailSource}</a></p>
        : <p><span className="font-medium">Email source:</span> {candidate.emailSource}</p>)}
      {candidate.lastVerifiedAt && <p><span className="font-medium">Founder profile verified:</span> {candidate.lastVerifiedAt.slice(0, 10)}</p>}
    </div>
    <FounderProfileEvidence facts={candidate.founderProfileFacts ?? []} />
    <div>
      <h3 className="text-sm font-semibold">Published contact records</h3>
      {candidate.contacts.length > 0 && <ul className="mt-2 space-y-2">{candidate.contacts.map((contact) => <li key={contact.id} className="rounded-xl border border-[#e3e9e3] bg-white p-3">
        <p className="break-all text-sm font-medium">{contact.email}</p>
        <p className="mt-1 text-xs text-[#647168]">{contact.ownerType === 'FOUNDER' ? 'Founder-specific professional email' : 'General company contact email'} · {emailPublicationStatus(contact.verificationStatus)}</p>
        {safeExternalUrl(contact.sourceUrl) && <a href={safeExternalUrl(contact.sourceUrl) ?? undefined} target="_blank" rel="noopener noreferrer" className="mt-1 block break-all text-xs text-[#276444] underline">{contact.sourceTitle || contact.sourceUrl}</a>}
        {contact.verificationMethod && <p className="mt-1 text-xs text-[#718077]">{contact.verificationMethod.replaceAll('_', ' ').toLowerCase()}</p>}
        {evidenceDetails(contact.evidence).map(([label, value]) => <p key={label} className="mt-1 text-xs leading-5 text-[#647168]">
          <span className="font-medium">{label}:</span> {value}
        </p>)}
      </li>)}</ul>}
      {!hasCompanyContact && <p className="mt-2 text-xs text-[#718077]">General company contact email: Email not found.</p>}
      <p className="mt-2 text-xs text-[#718077]">An MX/domain check does not verify that a specific mailbox exists.</p>
    </div>
    <div className="flex flex-wrap gap-4 text-sm font-semibold text-[#276444]">
      {companyWebsiteUrl && <a href={companyWebsiteUrl} target="_blank" rel="noopener noreferrer" className="underline">Company website ↗</a>}
      {founderProfileUrl && <a href={founderProfileUrl} target="_blank" rel="noopener noreferrer" className="underline">Founder profile ↗</a>}
    </div>
    <div className="min-w-0">
      <h3 className="text-sm font-semibold">Sources and evidence</h3>
      {candidate.sources.length === 0
        ? <p className="mt-2 text-sm text-[#718077]">No source records are attached yet.</p>
        : <details className="group mt-2 overflow-hidden rounded-xl border border-[#e3e9e3] bg-white">
          <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-3 py-3 text-sm font-medium text-[#276444] hover:bg-[#f7faf7] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[#276444] [&::-webkit-details-marker]:hidden">
            <span>View {candidate.sources.length} source {candidate.sources.length === 1 ? 'reference' : 'references'}</span>
            <svg aria-hidden="true" viewBox="0 0 20 20" fill="none" className="h-4 w-4 shrink-0 transition-transform group-open:rotate-180">
              <path d="m5 7.5 5 5 5-5" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" />
            </svg>
          </summary>
          <ul className="max-h-96 divide-y divide-[#e3e9e3] overflow-y-auto border-t border-[#e3e9e3]">
            {candidate.sources.map((source) => {
              const sourceUrl = safeExternalUrl(source.sourceUrl);
              const details = evidenceDetails(source.evidenceNote);
              return <li key={source.id} className="min-w-0 p-3 [overflow-wrap:anywhere]">
                {sourceUrl
                  ? <a href={sourceUrl} target="_blank" rel="noopener noreferrer" className="break-all text-sm font-medium text-[#276444] underline">
                    {sourceKindLabel(source.sourceKind)} source ↗
                  </a>
                  : <p className="text-sm font-medium">{sourceKindLabel(source.sourceKind)} source (unsafe URL hidden)</p>}
                {details.length > 0
                  ? <dl className="mt-2 space-y-2">{details.map(([label, value]) => <div key={label}>
                    <dt className="text-[11px] font-semibold uppercase tracking-wide text-[#718077]">{label}</dt>
                    <dd className="mt-0.5 whitespace-pre-wrap break-words text-xs leading-5 text-[#526158]">{value}</dd>
                  </div>)}</dl>
                  : <p className="mt-2 text-xs text-[#718077]">{source.fieldName.replaceAll('_', ' ')}</p>}
              </li>;
            })}
          </ul>
        </details>}
    </div>

    {candidate.recordStatus === 'REJECTED' && <p className="rounded-xl bg-red-50 p-3 text-sm text-red-800">This lead was rejected during source review and is excluded from matching.</p>}

    {(candidate.recordStatus !== 'REJECTED' || draft) && <section className="border-t border-[#e4eae4] pt-5">
      <div className="mb-4 rounded-xl bg-[#f4f7f2] p-3">
        <p className="text-xs font-semibold uppercase tracking-wide text-[#46705a]">Email workflow</p>
        <ol className="mt-2 grid gap-1 text-xs leading-5 text-[#526158] sm:grid-cols-2">
          <li>1. Generate or open a saved draft.</li>
          <li>2. Review and edit it.</li>
          <li>3. Save your edits and confirm the founder recipient.</li>
          <li>4. Send the draft to the configured test inbox; the founder email is display/audit only.</li>
          <li className="sm:col-span-2">5. Use Outreach Tracker for replies, meetings, and follow-ups.</li>
        </ol>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2"><div><h3 className="font-semibold">Personalized introduction</h3><p className="mt-1 text-xs text-[#718077]">New and regenerated drafts use deterministic templates, not AI. Existing saved drafts may predate this change.</p></div>{!draft && candidate.recordStatus !== 'REJECTED' && <button type="button" onClick={onGenerate} disabled={draftBusy || draftLoading} className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">{draftBusy ? 'Creating…' : 'Generate draft'}</button>}</div>
      {draftError && <p role="alert" className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red-800">{draftError}</p>}
      {draftLoading ? <p className="mt-3 text-sm text-[#718077]">Checking for a saved draft…</p> : draft ? <>
        <p className="mt-3 text-xs font-semibold text-[#52705b]">{draft.limitedPersonalization
          ? 'Limited personalisation — insufficient shared evidence.'
          : draft.factualBasis.includes('Draft generation: Template-generated, not AI-generated.')
            ? 'Template-generated, not AI-generated.'
            : 'Saved draft; original generation method is not recorded.'}</p>
        <form className="mt-4 space-y-3" onSubmit={onSaveDraft}>
          <label className="block text-xs font-semibold">Subject<input className="form-input mt-1" required maxLength={500} value={draft.subject} onChange={(event) => setDraft({ ...draft, subject: event.target.value })} />{draftFieldErrors.subject && <span className="mt-1 block font-normal text-red-800">{draftFieldErrors.subject}</span>}</label>
          <label className="block text-xs font-semibold">Email body<textarea className="form-input mt-1" required rows={11} maxLength={12000} value={draft.body} onChange={(event) => setDraft({ ...draft, body: event.target.value })} />{draftFieldErrors.body && <span className="mt-1 block font-normal text-red-800">{draftFieldErrors.body}</span>}</label>
          <div className="flex flex-wrap gap-2">
            <button disabled={draftBusy} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">{draftBusy ? 'Saving…' : 'Save draft edits'}</button>
            {candidate.recordStatus !== 'REJECTED' && <>
              <button type="button" disabled={draftBusy} onClick={onMarkDraftReviewed} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">Record email reviewed</button>
              <button type="button" disabled={draftBusy} onClick={() => {
                if (window.confirm('Regeneration replaces the current generated draft, including any unsaved manual edits. Continue?')) onGenerate();
              }} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">{draftBusy ? 'Generating…' : 'Regenerate this founder’s draft'}</button>
            </>}
          </div>
          <p className="text-xs text-[#718077]">Regeneration replaces the current generated subject and body, including unsaved edits.</p>
        </form>
        <details className="mt-3 rounded-xl bg-[#f4f7f2] p-3"><summary className="cursor-pointer text-xs font-semibold">Personalization and facts used</summary>
          {draft.personalizationSummary && <p className="mt-2 text-xs leading-5 text-[#647168]">{draft.personalizationSummary}</p>}
          {draft.missingInformationWarnings && draft.missingInformationWarnings.length > 0 && <ul className="mt-2 list-disc space-y-1 pl-5 text-xs leading-5 text-[#80612a]">{draft.missingInformationWarnings.map((warning) => <li key={warning}>{warning}</li>)}</ul>}
          {draft.personalizationEvidence && draft.personalizationEvidence.length > 0
            ? <ul className="mt-3 space-y-3">{draft.personalizationEvidence.map((item, index) => {
              const sourceUrl = safeExternalUrl(item.sourceUrl);
              return <li key={`${item.candidateFact}-${index}`} className="rounded-lg bg-white p-3 text-xs leading-5 text-[#526158]">
                <p><strong>Candidate fact:</strong> {item.candidateFact}</p>
                <p><strong>Founder/company fact:</strong> {item.founderCompanyFact}</p>
                <p><strong>Why it is relevant:</strong> {item.relevance}</p>
                <p><strong>Support:</strong> {item.supportStatus === 'DIRECTLY_SUPPORTED' ? 'Directly supported' : 'Unavailable'}</p>
                {sourceUrl
                  ? <a href={sourceUrl} target="_blank" rel="noopener noreferrer" className="break-all text-[#276444] underline">Source ↗</a>
                  : <p>Source URL unavailable</p>}
              </li>;
            })}</ul>
            : <ul className="mt-2 list-disc space-y-1 pl-5 text-xs leading-5 text-[#647168]">{draft.factualBasis.filter((fact) => !fact.startsWith('Draft generation: ') && !fact.startsWith('Personalization summary: ') && !fact.startsWith('Missing information: ')).map((fact) => <li key={fact}>{fact}</li>)}</ul>}
        </details>
        <div className="mt-4 rounded-xl border border-[#e0e7e0] bg-white p-3">
          <div className="mb-3 rounded-lg bg-[#f4f7f2] p-3 text-xs leading-5">
            <p className="font-semibold">Intended founder recipient</p>
            <p className="mt-1 break-all">{draft.founderEmail || 'No published founder email available.'}</p>
            <p className="mt-1 text-[#647168]">Publication and verification: {emailPublicationLabel(draft.founderEmail, draft.founderEmailStatus)}</p>
            {draft.founderEmailSourceUrl && safeExternalUrl(draft.founderEmailSourceUrl) && <a
              href={safeExternalUrl(draft.founderEmailSourceUrl) ?? undefined}
              target="_blank" rel="noopener noreferrer" className="mt-1 block break-all text-[#276444] underline">
              Founder email source ↗
            </a>}
            {!draft.sendable && <p role="status" className="mt-2 font-semibold text-[#80612a]">{draft.sendabilityMessage || 'No published founder email available.'}</p>}
            {draft.lastSendStatus && <p className="mt-2 text-[#647168]">
              Last send: {draft.lastSendStatus.replaceAll('_', ' ').toLowerCase()}
              {draft.lastSendRecipient ? ` to ${draft.lastSendRecipient}` : ''}
              {draft.lastSendCompletedAt ? ` · ${formatActivityDate(draft.lastSendCompletedAt)}` : ''}
              {draft.lastSendStatus === 'SMTP_ACCEPTED' ? ' · final delivery not confirmed' : ''}
            </p>}
          </div>
          <label className="mt-3 flex items-start gap-2 text-xs leading-5">
            <input className="mt-1" type="checkbox" checked={attachResume}
              disabled={!resumeAvailable} onChange={(event) => setAttachResume(event.target.checked)} />
            Attach my saved resume
          </label>
          {!resumeAvailable && <p className="mt-1 text-xs text-[#80612a]">
            {resumeAvailabilityMessage || 'No uploaded resume file is available for this account.'}
          </p>}
          {!testInboxConfigured && <p role="alert" className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red-800">
            {testInboxChecked
              ? testInboxError || 'The test inbox is not configured. Sending is blocked.'
              : 'Checking the configured test inbox. Sending is disabled until it is verified.'}
          </p>}
          <button type="button" disabled={!testInboxConfigured || draftBusy || sendingDraft}
            onClick={onSendDraft}
            className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">
            {sendingDraft ? 'Submitting…' : draft.sendRequiresConfirmation ? 'Confirm new test delivery' : 'Send to test inbox'}
          </button>
          <p className="mt-2 text-xs leading-5 text-[#718077]">Actual SMTP delivery is redirected to OUTREACH_TEST_RECIPIENT. The founder address above is audit/display only. SMTP acceptance does not confirm delivery and does not mark the founder contacted.</p>
        </div>
      </> : <p className="mt-3 text-sm text-[#718077]">Generate a draft from the profile and records currently available. Missing facts will be identified transparently.</p>}
    </section>}
  </div>;
}

type OutreachDialogType =
  | 'CONTACTED_MANUALLY'
  | 'RESPONSE_RECEIVED'
  | 'MEETING_SCHEDULED'
  | 'FOLLOW_UP_SCHEDULED'
  | 'NOTE_ADDED'
  | 'STATUS_CHANGED';

function OutreachCard({
  item, onActivity, onUpdateActivity, onCompleteActivity, onOutreachChanged,
  onActivitiesChanged, onClearNextAction, onUpdateNextAction, onDelete, onOpen,
}: {
  item: OutreachItem;
  onActivity: (request: OutreachActivityRequest) => Promise<OutreachActivityResponse>;
  onUpdateActivity: (activityId: string, request: OutreachActivityRequest) => Promise<OutreachActivityResponse>;
  onCompleteActivity: (activityId: string) => Promise<OutreachActivityResponse>;
  onOutreachChanged: (item: OutreachItem) => void;
  onActivitiesChanged: (activities: OutreachActivity[]) => void;
  onClearNextAction: () => Promise<void>;
  onUpdateNextAction: (nextAction: string, followUpDate: string | null) => Promise<OutreachItem>;
  onDelete: () => Promise<void>;
  onOpen: () => void;
}) {
  const [dialogType, setDialogType] = useState<OutreachDialogType | null>(null);
  const [targetStatus, setTargetStatus] = useState<'SAVED' | 'DRAFT_READY' | 'NOT_INTERESTED' | 'CLOSED'>('CLOSED');
  const [activityToEdit, setActivityToEdit] = useState<OutreachActivity | null>(null);
  const [details, setDetails] = useState('');
  const [occurredAt, setOccurredAt] = useState(localDateTimeString);
  const [meetingAt, setMeetingAt] = useState('');
  const [followUpDate, setFollowUpDate] = useState('');
  const [nextAction, setNextAction] = useState('');
  const [contactConfirmed, setContactConfirmed] = useState(false);
  const [activitySaving, setActivitySaving] = useState(false);
  const [clearingNextAction, setClearingNextAction] = useState(false);
  const [nextActionEditorOpen, setNextActionEditorOpen] = useState(false);
  const [nextActionDraft, setNextActionDraft] = useState(item.nextAction ?? '');
  const [nextActionDateDraft, setNextActionDateDraft] = useState(item.followUpDate ?? '');
  const [activityError, setActivityError] = useState('');
  const [timelineOpen, setTimelineOpen] = useState(false);
  const [timelineLoading, setTimelineLoading] = useState(false);
  const [timelineLoaded, setTimelineLoaded] = useState(false);
  const [timelineError, setTimelineError] = useState('');
  const [activities, setActivities] = useState<OutreachActivity[]>([]);
  const [moreActionsOpen, setMoreActionsOpen] = useState(false);
  const [deleteDialogOpen, setDeleteDialogOpen] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState('');
  const [activityToDelete, setActivityToDelete] = useState<OutreachActivity | null>(null);
  const [deletingActivity, setDeletingActivity] = useState(false);
  const [completingActivityId, setCompletingActivityId] = useState<string | null>(null);
  const [activityDeleteError, setActivityDeleteError] = useState('');
  const [activityDeleteNotice, setActivityDeleteNotice] = useState('');

  function openAction(type: OutreachDialogType,
                      status?: 'SAVED' | 'DRAFT_READY' | 'NOT_INTERESTED' | 'CLOSED',
                      activity?: OutreachActivity) {
    setDialogType(type);
    setActivityToEdit(activity ?? null);
    setMoreActionsOpen(false);
    setTargetStatus(status ?? 'CLOSED');
    setDetails(activity?.details ?? '');
    setOccurredAt(activity ? isoToDateTimeLocal(activity.occurredAt) : localDateTimeString());
    setMeetingAt(activity?.activityType === 'MEETING_SCHEDULED' && activity.scheduledFor
      ? isoToDateTimeLocal(activity.scheduledFor) : '');
    setFollowUpDate(activity?.activityType === 'FOLLOW_UP_SCHEDULED' && activity.scheduledFor
      ? activity.scheduledFor.slice(0, 10) : '');
    setNextAction(activity?.nextAction ?? '');
    setContactConfirmed(false);
    setActivityError('');
  }

  async function loadActivities() {
    setTimelineLoading(true);
    setTimelineError('');
    try {
      const loaded = await readJson<OutreachActivity[]>(await fetch(
        `/api/outreach/${item.founderId}/activities`,
      ));
      setActivities(loaded);
      setTimelineLoaded(true);
    } catch (error) {
      setTimelineError(userErrorMessage(error, 'Could not load the activity timeline.'));
    } finally {
      setTimelineLoading(false);
    }
  }

  async function toggleTimeline() {
    const opening = !timelineOpen;
    setTimelineOpen(opening);
    if (opening && !timelineLoaded && !timelineLoading) await loadActivities();
  }

  async function submitActivity(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!dialogType) return;
    setActivitySaving(true);
    setActivityError('');
    let request: OutreachActivityRequest;
    if (dialogType === 'CONTACTED_MANUALLY') {
      if (!activityToEdit && !contactConfirmed) {
        setActivityError('Confirm that you contacted the founder outside FounderReach.');
        setActivitySaving(false);
        return;
      }
      request = {
        activityType: dialogType,
        ...(!activityToEdit ? { confirmed: contactConfirmed } : {}),
        occurredAt: dateTimeLocalToIso(occurredAt),
        ...(details.trim() ? { details: details.trim() } : {}),
      };
    } else if (dialogType === 'RESPONSE_RECEIVED') {
      request = {
        activityType: dialogType,
        details: details.trim(),
        occurredAt: dateTimeLocalToIso(occurredAt),
      };
    } else if (dialogType === 'MEETING_SCHEDULED') {
      request = {
        activityType: dialogType,
        meetingAt: dateTimeLocalToIso(meetingAt),
        ...(details.trim() ? { details: details.trim() } : {}),
      };
    } else if (dialogType === 'FOLLOW_UP_SCHEDULED') {
      request = {
        activityType: dialogType,
        nextAction: nextAction.trim(),
        followUpDate,
        ...(details.trim() ? { details: details.trim() } : {}),
      };
    } else if (dialogType === 'NOTE_ADDED') {
      request = { activityType: dialogType, details: details.trim() };
    } else {
      request = {
        activityType: dialogType,
        newStatus: targetStatus,
        details: `Status changed to ${statusName(targetStatus)}.`,
      };
    }
    try {
      const result = activityToEdit
        ? await onUpdateActivity(activityToEdit.id, request)
        : await onActivity(request);
      if (timelineLoaded) {
        setActivities((current) => {
          const next = activityToEdit
            ? current.map((activity) => activity.id === result.activity.id ? result.activity : activity)
            : [...current, result.activity];
          return next.sort((a, b) =>
            Date.parse(a.occurredAt) - Date.parse(b.occurredAt)
            || Date.parse(a.recordedAt) - Date.parse(b.recordedAt));
        });
      }
      setDialogType(null);
      setActivityToEdit(null);
    } catch (error) {
      setActivityError(userErrorMessage(error, 'Could not record this activity.'));
    } finally {
      setActivitySaving(false);
    }
  }

  async function confirmDelete() {
    setDeleting(true);
    setDeleteError('');
    try { await onDelete(); }
    catch (error) { setDeleteError(userErrorMessage(error, 'Could not delete the outreach record.')); }
    finally { setDeleting(false); }
  }

  async function confirmDeleteActivity() {
    if (!activityToDelete) return;
    setDeletingActivity(true);
    setActivityDeleteError('');
    try {
      const updatedOutreach = await readJson<OutreachItem>(await fetch(
        `/api/outreach/${item.founderId}/activities/${activityToDelete.id}`,
        { method: 'DELETE' },
      ));
      const remaining = activities.filter((activity) => activity.id !== activityToDelete.id);
      setActivities(remaining);
      onActivitiesChanged(remaining);
      onOutreachChanged(updatedOutreach);
      setActivityToDelete(null);
      setActivityDeleteNotice('Activity removed from the timeline.');
    } catch (error) {
      setActivityDeleteError(userErrorMessage(error, 'Could not remove this activity.'));
    } finally {
      setDeletingActivity(false);
    }
  }

  async function completeActivity(activity: OutreachActivity) {
    setCompletingActivityId(activity.id);
    setActivityDeleteError('');
    try {
      const result = await onCompleteActivity(activity.id);
      setActivities((current) => current.map((item) => item.id === result.activity.id
        ? result.activity : item));
    } catch (error) {
      setActivityDeleteError(userErrorMessage(error, 'Could not complete this scheduled action.'));
    } finally {
      setCompletingActivityId(null);
    }
  }

  async function clearNextAction() {
    setClearingNextAction(true);
    setActivityError('');
    try {
      await onClearNextAction();
    } catch (error) {
      setActivityError(userErrorMessage(error, 'Could not clear the next action.'));
    } finally {
      setClearingNextAction(false);
    }
  }

  async function saveNextAction(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const action = nextActionDraft.trim();
    if (!action) {
      setActivityError('Describe the next action, or use Clear next action.');
      return;
    }
    setClearingNextAction(true);
    setActivityError('');
    try {
      await onUpdateNextAction(action, nextActionDateDraft || null);
      setNextActionEditorOpen(false);
    } catch (error) {
      setActivityError(userErrorMessage(error, 'Could not update the next action.'));
    } finally {
      setClearingNextAction(false);
    }
  }

  function editNextAction() {
    setNextActionDraft(item.nextAction ?? '');
    setNextActionDateDraft(item.followUpDate ?? '');
    setActivityError('');
    setNextActionEditorOpen(true);
  }

  const dialogTitle = activityToEdit ? `Edit ${activityName(activityToEdit.activityType).toLowerCase()}`
    : dialogType === 'CONTACTED_MANUALLY' ? 'Record founder contact'
    : dialogType === 'RESPONSE_RECEIVED' ? 'Record response'
      : dialogType === 'MEETING_SCHEDULED' ? 'Schedule a meeting'
        : dialogType === 'FOLLOW_UP_SCHEDULED' ? 'Schedule a follow-up'
          : dialogType === 'NOTE_ADDED' ? 'Add a note'
            : targetStatus === 'NOT_INTERESTED' ? 'Mark not interested'
              : targetStatus === 'SAVED' ? 'Mark saved'
                : targetStatus === 'DRAFT_READY' ? 'Mark draft ready' : 'Close outreach';
  const latestActivity = item.latestActivity;

  const followUpState = item.followUpDate ? followUpUrgency(item.followUpDate) : null;
  const followUpTone = followUpState === 'overdue'
    ? 'border-red-200 bg-red-50 text-red-800'
    : followUpState === 'today'
      ? 'border-amber-200 bg-amber-50 text-[#80612a]'
      : 'border-[#dce5dc] bg-[#f7f9f6] text-[#526158]';

  return <article id={`outreach-${item.founderId}`} className="rounded-2xl border border-[#e0e7e0] p-4">
    <div className="flex flex-wrap items-start justify-between gap-3">
      <button type="button" onClick={onOpen} className="text-left">
        <h2 className="font-semibold">{item.founderName}</h2>
        <p className="mt-1 text-sm text-[#5e6c63]">{item.founderRole || 'Founder'} · {item.companyName}</p>
        <p className="mt-1 text-xs text-[#718077]">{item.companyStatus}</p>
      </button>
      <div className="flex flex-wrap items-center gap-2">
        <span className="rounded-full bg-[#f4f7f2] px-2.5 py-1 text-xs font-semibold">{statusName(item.status)}</span>
        <span className="rounded-full border border-[#dce5dc] px-2.5 py-1 text-xs">
          {item.hasEmailDraft ? `Draft available${item.lastSendStatus ? ` · ${sendStateName(item.lastSendStatus)}` : ''}` : 'No draft'}
        </span>
        <button type="button" aria-label={`Delete outreach record for ${item.founderName} at ${item.companyName}`} title="Delete outreach record" disabled={activitySaving || deleting} onClick={() => { setDeleteError(''); setDeleteDialogOpen(true); }} className="rounded-lg border border-[#e1c4c4] p-2 text-[#963d3d] hover:bg-red-50 disabled:opacity-50"><svg aria-hidden="true" viewBox="0 0 20 20" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="1.7"><path d="M3.5 5.5h13M8 5.5V3.8h4v1.7m-6.5 0 .7 11h7.6l.7-11M8.2 8.2v5.5m3.6-5.5v5.5" strokeLinecap="round" strokeLinejoin="round" /></svg></button>
      </div>
    </div>

    <section className="mt-4 grid gap-3 sm:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)]">
      <div className={`rounded-xl border p-4 ${followUpTone}`}>
        <p className="text-xs font-semibold uppercase tracking-wide">Next action</p>
        <p className="mt-1 text-lg font-semibold">{item.nextAction || 'Not set'}</p>
        <p className="mt-2 text-sm">
          <strong>Follow-up date:</strong> {item.followUpDate ? formatCalendarDate(item.followUpDate) : 'Not scheduled'}
        </p>
        {item.followUpDate && <p className="mt-1 text-xs font-semibold">{followUpLabel(item.followUpDate)}</p>}
        <button type="button" disabled={clearingNextAction || activitySaving || deleting} onClick={editNextAction} className="mt-3 rounded-md border border-current px-2 py-1 text-xs font-semibold disabled:opacity-50">
          Edit next action
        </button>
        {(item.nextAction || item.followUpDate) && <button type="button" disabled={clearingNextAction || activitySaving || deleting} onClick={() => void clearNextAction()} className="mt-3 rounded-md border border-current px-2 py-1 text-xs font-semibold disabled:opacity-50">
          {clearingNextAction ? 'Clearing…' : 'Clear next action'}
        </button>}
        {activityError && !dialogType && <p role="alert" className="mt-2 text-xs font-semibold">{activityError}</p>}
        {nextActionEditorOpen && <form onSubmit={saveNextAction} className="mt-3 space-y-2 border-t border-current/20 pt-3">
          <label className="block text-xs font-semibold">Next action
            <input className="form-input mt-1" required maxLength={1000} value={nextActionDraft} onChange={(event) => setNextActionDraft(event.target.value)} />
          </label>
          <label className="block text-xs font-semibold">Follow-up date (optional)
            <input className="form-input mt-1" type="date" min={localDateString()} value={nextActionDateDraft} onChange={(event) => setNextActionDateDraft(event.target.value)} />
          </label>
          <div className="flex gap-2">
            <button type="submit" disabled={clearingNextAction} className="rounded-md bg-[#245d42] px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-50">{clearingNextAction ? 'Saving…' : 'Save next action'}</button>
            <button type="button" disabled={clearingNextAction} onClick={() => { setNextActionEditorOpen(false); setActivityError(''); }} className="rounded-md border border-current px-3 py-1.5 text-xs font-semibold disabled:opacity-50">Cancel</button>
          </div>
        </form>}
      </div>
      <div className="rounded-xl bg-[#f7f9f6] p-4 text-sm">
        <p className="text-xs font-semibold uppercase tracking-wide text-[#647168]">Last recorded activity</p>
        <p className="mt-1 font-semibold">{latestActivity
          ? activityName(latestActivity.activityType)
          : 'No activity recorded yet.'}</p>
        {latestActivity && <>
          <p className="mt-1 text-xs text-[#647168]">Occurred {formatActivityDate(latestActivity.occurredAt)}</p>
          <p className="mt-1 text-xs text-[#718077]">Recorded {formatActivityDate(latestActivity.recordedAt)}</p>
          {latestActivity.actorName && <p className="mt-1 text-xs text-[#718077]">By {latestActivity.actorName}</p>}
        </>}
      </div>
    </section>

    {item.notes && <p className="mt-3 rounded-lg border border-[#e6ebe5] p-3 text-sm leading-6">
      <strong>Existing notes:</strong> {item.notes}
    </p>}
    {item.lastSendStatus && <p className="mt-3 text-xs leading-5 text-[#647168]">
      Latest founder email: {sendStateName(item.lastSendStatus)}
      {item.lastSendRecipient ? ` · To ${item.lastSendRecipient}` : ''}
      {(item.lastSendCompletedAt || item.lastSendStartedAt)
        ? ` · ${formatActivityDate(item.lastSendCompletedAt || item.lastSendStartedAt || '')}` : ''}
    </p>}

    <div className="mt-4 flex flex-wrap gap-2">
      <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('CONTACTED_MANUALLY')} className="rounded-lg bg-[#245d42] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50">Log contact</button>
      <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('RESPONSE_RECEIVED')} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">Log response</button>
      <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('FOLLOW_UP_SCHEDULED')} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">Schedule follow-up</button>
      <div className="relative">
        <button type="button" aria-expanded={moreActionsOpen} aria-controls={`outreach-more-actions-${item.founderId}`} disabled={activitySaving || deleting} onClick={() => setMoreActionsOpen((open) => !open)} className="rounded-lg border border-[#bdc9bf] px-3 py-2 text-xs font-semibold disabled:opacity-50">More actions</button>
        {moreActionsOpen && <div id={`outreach-more-actions-${item.founderId}`} className="absolute left-0 top-full z-10 mt-1 flex min-w-48 flex-col rounded-xl border border-[#dce5dc] bg-white p-1 shadow-lg">
          <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('MEETING_SCHEDULED')} className="rounded-lg px-3 py-2 text-left text-xs font-semibold hover:bg-[#f4f7f2] disabled:opacity-50">Schedule meeting</button>
          <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('NOTE_ADDED')} className="rounded-lg px-3 py-2 text-left text-xs font-semibold hover:bg-[#f4f7f2] disabled:opacity-50">Add note</button>
          <button type="button" disabled={activitySaving || deleting || item.status === 'SAVED'} onClick={() => openAction('STATUS_CHANGED', 'SAVED')} className="rounded-lg px-3 py-2 text-left text-xs font-semibold hover:bg-[#f4f7f2] disabled:opacity-50">Mark saved</button>
          <button type="button" disabled={activitySaving || deleting || item.status === 'DRAFT_READY'} onClick={() => openAction('STATUS_CHANGED', 'DRAFT_READY')} className="rounded-lg px-3 py-2 text-left text-xs font-semibold hover:bg-[#f4f7f2] disabled:opacity-50">Mark draft ready</button>
          <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('STATUS_CHANGED', 'NOT_INTERESTED')} className="rounded-lg px-3 py-2 text-left text-xs font-semibold hover:bg-[#f4f7f2] disabled:opacity-50">Mark not interested</button>
          <button type="button" disabled={activitySaving || deleting} onClick={() => openAction('STATUS_CHANGED', 'CLOSED')} className="rounded-lg px-3 py-2 text-left text-xs font-semibold hover:bg-[#f4f7f2] disabled:opacity-50">Close</button>
        </div>}
      </div>
    </div>

    <section className="mt-4 border-t border-[#e6ebe5] pt-3">
      <button type="button" aria-expanded={timelineOpen} onClick={() => void toggleTimeline()} className="text-sm font-semibold text-[#276444]">
        {timelineOpen ? 'Hide activity timeline' : 'Show activity timeline'}
      </button>
      {timelineOpen && <div className="mt-3">
        {activityDeleteNotice && <p role="status" className="mb-3 rounded-lg bg-[#edf6ee] p-3 text-sm text-[#315b3e]">{activityDeleteNotice}</p>}
        {activityDeleteError && !activityToDelete && <p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red-800">{activityDeleteError}</p>}
        {timelineLoading ? <p className="text-sm text-[#718077]">Loading activity history…</p>
          : timelineError ? <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-800">{timelineError}</p>
            : activities.length === 0 ? <p className="text-sm text-[#718077]">No activity history has been recorded. Existing status was not reconstructed into invented events.</p>
              : <ol className="space-y-3 border-l border-[#d6e0d6] pl-4">{activities.map((activity) => <li key={activity.id} className="relative rounded-lg bg-[#f7f9f6] p-3">
                <span aria-hidden="true" className="absolute -left-[1.35rem] top-4 h-2 w-2 rounded-full bg-[#548162]" />
                <p className="text-sm font-semibold">{activityName(activity.activityType)}</p>
                <p className="mt-1 text-xs text-[#647168]">Occurred {formatActivityDate(activity.occurredAt)}</p>
                <p className="mt-1 text-xs text-[#718077]">Recorded {formatActivityDate(activity.recordedAt)}</p>
                {activity.actorName && <p className="mt-1 text-xs text-[#718077]">By {activity.actorName}</p>}
                {activity.scheduledFor && <p className="mt-2 text-sm font-medium text-[#526158]">
                  {activity.activityType === 'MEETING_SCHEDULED' ? 'Meeting time' : 'Scheduled for'}: {formatActivityDate(activity.scheduledFor)}
                </p>}
                {['FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED'].includes(activity.activityType)
                  && <p className={`mt-2 text-xs font-semibold ${activity.completedAt || activity.cancelledAt ? 'text-[#647168]' : 'text-[#8b6722]'}`}>
                    {activity.completedAt ? `Completed ${formatActivityDate(activity.completedAt)}`
                      : activity.cancelledAt ? `Cancelled ${formatActivityDate(activity.cancelledAt)}`
                        : 'Pending'}
                  </p>}
                {activity.activityType === 'MEETING_SCHEDULED' && !activity.scheduledFor
                  && <p className="mt-2 text-sm text-[#718077]">Meeting time unavailable for this historical activity.</p>}
                {activityDetails(activity) && <p className="mt-2 whitespace-pre-wrap text-sm leading-5 text-[#526158]">{activityDetails(activity)}</p>}
                {canEditActivity(activity) && <button type="button" aria-label={`Edit ${activityName(activity.activityType)} activity`} disabled={activitySaving || deletingActivity} onClick={() => openAction(activity.activityType, undefined, activity)} className="mt-2 rounded-md p-1 text-xs font-semibold text-[#276444] underline disabled:opacity-50">Edit activity</button>}
                {['FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED'].includes(activity.activityType)
                  && !activity.completedAt && !activity.cancelledAt && <button type="button" disabled={completingActivityId === activity.id || deletingActivity} onClick={() => void completeActivity(activity)} className="ml-2 mt-2 rounded-md p-1 text-xs font-semibold text-[#276444] underline disabled:opacity-50">
                    {completingActivityId === activity.id ? 'Completing…' : 'Mark complete'}
                  </button>}
                {canDeleteActivity(activity) && <button type="button" aria-label={`Remove ${activityName(activity.activityType)} activity recorded ${formatActivityDate(activity.recordedAt)}`} disabled={deletingActivity} onClick={() => { setActivityDeleteError(''); setActivityToDelete(activity); }} className="mt-2 rounded-md p-1 text-xs font-semibold text-[#963d3d] underline disabled:opacity-50">Remove activity</button>}
              </li>)}</ol>}
      </div>}
    </section>

    {dialogType && <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
      <form onSubmit={submitActivity} role={dialogType === 'CONTACTED_MANUALLY' ? 'alertdialog' : 'dialog'} aria-modal="true" aria-labelledby={`outreach-action-title-${item.founderId}`} className="w-full max-w-lg rounded-2xl bg-white p-6 shadow-xl">
        <h2 id={`outreach-action-title-${item.founderId}`} className="text-lg font-semibold">{dialogTitle}</h2>
        <p className="mt-2 text-sm leading-6 text-[#5e6c63]">
          {dialogType === 'CONTACTED_MANUALLY'
            ? `This records an action you already took outside FounderReach for ${item.founderName}. It will not send an email.`
            : dialogType === 'RESPONSE_RECEIVED'
              ? 'Record a response received outside FounderReach. This does not claim that FounderReach received it.'
              : dialogType === 'STATUS_CHANGED'
                ? `Update the relationship status for ${item.founderName} at ${item.companyName}.`
                : `Record this action for ${item.founderName} at ${item.companyName}.`}
        </p>
        {dialogType === 'CONTACTED_MANUALLY' && <>
          <label className="mt-4 block text-xs font-semibold">When did you contact them?<input className="form-input mt-1" type="datetime-local" required value={occurredAt} onChange={(event) => setOccurredAt(event.target.value)} /></label>
          <label className="mt-3 flex items-start gap-2 text-sm leading-5"><input type="checkbox" className="mt-1" checked={contactConfirmed} onChange={(event) => setContactConfirmed(event.target.checked)} />I confirm I actually contacted this founder outside FounderReach.</label>
          <label className="mt-3 block text-xs font-semibold">Optional context<textarea className="form-input mt-1" rows={3} maxLength={4000} value={details} onChange={(event) => setDetails(event.target.value)} /></label>
        </>}
        {dialogType === 'RESPONSE_RECEIVED' && <>
          <label className="mt-4 block text-xs font-semibold">Response date<input className="form-input mt-1" type="datetime-local" required value={occurredAt} onChange={(event) => setOccurredAt(event.target.value)} /></label>
          <label className="mt-3 block text-xs font-semibold">Response summary / context<textarea className="form-input mt-1" rows={4} maxLength={4000} required value={details} onChange={(event) => setDetails(event.target.value)} /></label>
        </>}
        {dialogType === 'MEETING_SCHEDULED' && <>
          <label className="mt-4 block text-xs font-semibold">Meeting date and time<input className="form-input mt-1" type="datetime-local" required value={meetingAt} onChange={(event) => setMeetingAt(event.target.value)} /></label>
          <label className="mt-3 block text-xs font-semibold">Preparation notes<textarea className="form-input mt-1" rows={3} maxLength={4000} value={details} onChange={(event) => setDetails(event.target.value)} /></label>
        </>}
        {dialogType === 'FOLLOW_UP_SCHEDULED' && <>
          <label className="mt-4 block text-xs font-semibold">Next action<input className="form-input mt-1" maxLength={1000} required value={nextAction} onChange={(event) => setNextAction(event.target.value)} placeholder="For example, send a follow-up note" /></label>
          <label className="mt-3 block text-xs font-semibold">Follow-up date<input className="form-input mt-1" type="date" min={localDateString()} required value={followUpDate} onChange={(event) => setFollowUpDate(event.target.value)} /></label>
          <label className="mt-3 block text-xs font-semibold">Optional context<textarea className="form-input mt-1" rows={3} maxLength={4000} value={details} onChange={(event) => setDetails(event.target.value)} /></label>
        </>}
        {dialogType === 'NOTE_ADDED' && <label className="mt-4 block text-xs font-semibold">Note<textarea className="form-input mt-1" rows={4} maxLength={4000} required value={details} onChange={(event) => setDetails(event.target.value)} /></label>}
        {dialogType === 'STATUS_CHANGED' && <p className="mt-4 rounded-lg bg-[#f4f7f2] p-3 text-sm font-medium">{statusName(targetStatus)}</p>}
        {activityError && <p role="alert" className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red-800">{activityError}</p>}
        <div className="mt-5 flex justify-end gap-2">
          <button type="button" disabled={activitySaving} onClick={() => setDialogType(null)} className="rounded-lg border border-[#bdc9bf] px-4 py-2 text-sm font-semibold disabled:opacity-50">Cancel</button>
          <button type="submit" disabled={activitySaving || (dialogType === 'CONTACTED_MANUALLY' && !activityToEdit && !contactConfirmed)} className="rounded-lg bg-[#245d42] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50">{activitySaving ? (activityToEdit ? 'Saving…' : 'Recording…') : activityToEdit ? 'Save changes' : dialogType === 'CONTACTED_MANUALLY' ? 'Confirm contact recorded' : 'Save activity'}</button>
        </div>
      </form>
    </div>}

    {deleteDialogOpen && <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
      <div role="alertdialog" aria-modal="true" aria-labelledby={`delete-outreach-title-${item.founderId}`} aria-describedby={`delete-outreach-description-${item.founderId}`} className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl">
        <h2 id={`delete-outreach-title-${item.founderId}`} className="text-lg font-semibold">Delete outreach record?</h2>
        <p id={`delete-outreach-description-${item.founderId}`} className="mt-2 text-sm leading-6 text-[#5e6c63]">Delete the tracking record for {item.founderName} at {item.companyName}? This also deletes this record’s activity timeline and associated meeting schedule rows. The founder, company, contacts, evidence, and saved email draft will remain.</p>
        {deleteError && <p role="alert" className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red-800">{deleteError}</p>}
        <div className="mt-5 flex justify-end gap-2">
          <button type="button" autoFocus disabled={deleting} onClick={() => { setDeleteDialogOpen(false); setDeleteError(''); }} className="rounded-lg border border-[#bdc9bf] px-4 py-2 text-sm font-semibold disabled:opacity-50">Cancel</button>
          <button type="button" disabled={deleting} onClick={() => void confirmDelete()} className="rounded-lg bg-[#963d3d] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50">{deleting ? 'Deleting…' : 'Delete'}</button>
        </div>
      </div>
    </div>}

    {activityToDelete && <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
      <div role="alertdialog" aria-modal="true" aria-labelledby={`delete-activity-title-${activityToDelete.id}`} className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl">
        <h2 id={`delete-activity-title-${activityToDelete.id}`} className="text-lg font-semibold">Remove this activity?</h2>
        <p className="mt-2 text-sm leading-6 text-[#5e6c63]">
          Remove “{activityName(activityToDelete.activityType)}” recorded {formatActivityDate(activityToDelete.recordedAt)} from this founder’s timeline? The outreach status and next action may be recalculated from remaining activities. This does not undo an action taken outside FounderReach.
        </p>
        {activityDeleteError && <p role="alert" className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red-800">{activityDeleteError}</p>}
        <div className="mt-5 flex justify-end gap-2">
          <button type="button" autoFocus disabled={deletingActivity} onClick={() => { setActivityToDelete(null); setActivityDeleteError(''); }} className="rounded-lg border border-[#bdc9bf] px-4 py-2 text-sm font-semibold disabled:opacity-50">Cancel</button>
          <button type="button" disabled={deletingActivity} onClick={() => void confirmDeleteActivity()} className="rounded-lg bg-[#963d3d] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50">{deletingActivity ? 'Removing…' : 'Remove activity'}</button>
        </div>
      </div>
    </div>}
  </article>;
}