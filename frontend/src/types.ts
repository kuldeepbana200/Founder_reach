export type DiscoveryCandidate = {
  entityId: string;
  name: string;
  description: string;
  industry: string;
  location: string;
  founderEntityId: string;
  founderName: string;
  founderIdentityStatus: string;
  founderSourceReviewStatus?: string;
  founderRole?: string | null;
  founderEmail?: string | null;
  founderEmailSourceUrl?: string | null;
  founderEmailStatus?: string | null;
  hasUsableFounderEmail?: boolean;
  founderExpertise?: string[];
  founderRecordId?: string;
  savedByCurrentUser: boolean;
  founderDescription: string;
  inception: string;
  websiteUrl: string;
  sourceUrl: string;
  matchReasons: string[];
  matchAssessment?: MatchAssessment | null;
};

export type DiscoveryResearchResponse = {
  companyName: string;
  founders: Array<{
    founderId: string;
    name: string;
    wikidataDescription: string;
    wikidataEntityId: string;
    backgroundStatus: string;
    professionalBackground: string;
    supportingEvidence: string;
    publicPagesRead: number;
    backgroundSourceUrls: string[];
  }>;
  founderInfoMessage: string;
  publicSearchStatus: string;
  backgroundResearchStatus: string;
  sources: Array<{
    title: string;
    url: string;
    snippet: string;
    evidence: string;
    error: string;
  }>;
};

export type WorkExperience = {
  companyName: string;
  roleTitle: string;
  description: string;
  technologies: string;
  startDate: string;
  endDate: string;
  currentRole: boolean;
};

export type CandidateProject = {
  title: string;
  description: string;
  technologies: string;
};

export type CandidateEducation = {
  institutionName: string;
  degree: string;
  fieldOfStudy: string;
  startYear: string;
  graduationYear: string;
  grade: string;
  location: string;
};

export type CandidateProfile = {
  id?: string;
  displayName: string;
  institutionName: string;
  degree: string;
  fieldOfStudy: string;
  graduationYear: number | '';
  educationGrade: string;
  educationLocation: string;
  skills: string[];
  interests: string[];
  preferredRoles: string[];
  preferredLocations: string[];
  educations: CandidateEducation[];
  experiences: WorkExperience[];
  projects: CandidateProject[];
  legacyEducation?: string;
  legacyExperience?: string;
};

export type SavedCandidate = {
  startupId: string;
  founderId: string;
  companyName: string;
  websiteUrl: string;
  companyDomain: string | null;
  industry: string;
  location: string;
  companyDescription: string;
  recordStatus: 'CANDIDATE' | 'VERIFIED' | 'REJECTED' | string;
  companyStatus: string;
  founderName: string;
  identityStatus: string;
  sourceReviewStatus: string | null;
  curatedSeed: boolean;
  founderRole: string;
  founderDescription: string;
  founderProfileUrl: string;
  founderEmail: string;
  emailSource: string;
  emailStatus: string;
  emailVerifiedAt: string | null;
  lastVerifiedAt: string | null;
  savedAt: string | null;
  companyEntityId: string;
  founderEntityId: string;
  sources: SourceRecord[];
  contacts: ContactRecord[];
  founderProfileFacts?: FounderProfileFact[];
  companyEvidence?: Array<{
    sourceRecordId: string;
    fieldName: string;
    sourceUrl: string | null;
    sourceType: string | null;
    evidenceNote: string | null;
    observedAt: string;
  }>;
  savedByCurrentUser: boolean;
};

export type FounderProfileFact = {
  sourceRecordId: string;
  fieldName: string;
  factType: string;
  value: string;
  sourceUrl: string;
  sourceType: string;
  observedAt: string;
};

export type MatchEvidenceLink = {
  factType: string | null;
  value: string;
  sourceType: string | null;
  sourceUrl: string | null;
};

export type MatchDimensionScore = {
  key: string;
  label: string;
  score: number;
  maximum: number;
  supportingReasons: string[];
  evidence: MatchEvidenceLink[];
  missingData: string[];
};

export type MatchAssessment = {
  score: number;
  category: 'STRONG_ALIGNMENT' | 'RELEVANT' | 'EXPLORE' | 'NO_SUPPORTED_OVERLAP' | string;
  categoryLabel: string;
  dimensions: MatchDimensionScore[];
  evidenceCoverage: {
    availableDimensions: number;
    totalDimensions: number;
    unavailableDimensions: string[];
  };
  topCommonalities: string[];
  missingData: string[];
  candidateProfileGaps: string[];
};

export type ContactRecord = {
  id: string;
  email: string;
  ownerType: 'FOUNDER' | 'COMPANY' | string;
  contactType: string;
  discoverySource: string;
  sourceUrl: string | null;
  sourceTitle: string | null;
  discoveredAt: string;
  verificationStatus: string;
  lastVerifiedAt: string | null;
  verificationMethod: string | null;
  evidence: string | null;
  confidence: number | null;
};

export type SourceRecord = {
  id: string;
  fieldName: string;
  sourceUrl: string;
  sourceKind: string;
  evidenceNote: string;
  observedAt: string;
};

export type FounderMatch = {
  startupId: string;
  founderId: string;
  companyName: string;
  websiteUrl: string;
  industry: string;
  location: string;
  companyDescription: string;
  recordStatus: string;
  companyStatus: string;
  founderName: string;
  founderRole: string;
  founderProfileUrl: string;
  score: number;
  industryScore: number;
  skillScore: number;
  roleScore: number;
  locationScore: number;
  reasons: string[];
  savedByCurrentUser: boolean;
  matchAssessment?: MatchAssessment | null;
};

export type OutreachStatus =
  | 'SAVED'
  | 'DRAFT_READY'
  | 'CONTACTED'
  | 'REPLIED'
  | 'MEETING'
  | 'NOT_INTERESTED'
  | 'CLOSED';

export type OutreachActivityType =
  | 'DRAFT_PREPARED'
  | 'DRAFT_EDITED'
  | 'EMAIL_REVIEWED'
  | 'TEST_EMAIL_SENT_TO_SELF'
  | 'FOUNDER_EMAIL_SENT'
  | 'TEST_REDIRECTED_DELIVERY'
  | 'CONTACTED_MANUALLY'
  | 'RESPONSE_RECEIVED'
  | 'FOLLOW_UP_SCHEDULED'
  | 'MEETING_SCHEDULED'
  | 'NOTE_ADDED'
  | 'STATUS_CHANGED'
  | 'LEGACY_STATE_SNAPSHOT'
  | 'OUTREACH_TRACKING_STARTED';

export type OutreachActivity = {
  id: string;
  activityType: OutreachActivityType;
  details: string | null;
  occurredAt: string;
  recordedAt: string;
  scheduledFor: string | null;
  nextAction: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  actorName: string | null;
  statusBefore: string | null;
  statusAfter: string | null;
};

export type OutreachActivityRequest = {
  activityType: OutreachActivityType;
  confirmed?: boolean;
  details?: string;
  occurredAt?: string;
  nextAction?: string;
  followUpDate?: string;
  meetingAt?: string;
  newStatus?: OutreachStatus;
};

export type OutreachActivityResponse = {
  outreach: OutreachItem;
  activity: OutreachActivity;
};

export type OutreachItem = {
  founderId: string;
  companyName: string;
  founderName: string;
  companyStatus: string;
  founderRole: string | null;
  status: string;
  nextAction: string | null;
  followUpDate: string | null;
  notes: string | null;
  createdAt: string;
  updatedAt: string;
  latestActivity: OutreachActivity | null;
  hasEmailDraft: boolean;
  lastSendStatus: string | null;
  lastSendRecipient: string | null;
  lastSendStartedAt: string | null;
  lastSendCompletedAt: string | null;
};

export type EmailDraft = {
  id: string;
  founderId: string;
  companyName: string;
  founderName: string;
  subject: string;
  body: string;
  factualBasis: string[];
  founderEmail: string | null;
  founderEmailSourceUrl: string | null;
  founderEmailStatus: string | null;
  sendable: boolean;
  sendabilityMessage: string;
  legacyCampaignDraftId: string | null;
  legacyCampaignName: string | null;
  legacyCampaignStatus: string | null;
  reviewedAt: string | null;
  sendRequiresConfirmation: boolean;
  lastSendStatus: string | null;
  lastSendRecipient: string | null;
  lastSendStartedAt: string | null;
  lastSendCompletedAt: string | null;
  personalizationSummary?: string;
  missingInformationWarnings?: string[];
  personalizationEvidence?: PersonalizationEvidence[];
  limitedPersonalization?: boolean;
  updatedAt: string;
  testRecipient: string | null;
  testSubmittedAt: string | null;
  testSendStatus: string | null;
};

export type TestInboxStatus = {
  configured: boolean;
  errorCode: string | null;
  message: string | null;
};

export type ResumeAttachmentAvailability = {
  available: boolean;
  message: string | null;
};

export type FounderEmailSendResult = {
  draftId: string;
  founderId: string;
  founderName: string;
  companyName: string;
  recipientEmail: string | null;
  status: 'NOT_ATTEMPTED' | 'SENDING' | 'SMTP_ACCEPTED' | 'FAILED' | 'SKIPPED' | 'UNKNOWN' | string;
  message: string;
  submittedAt: string | null;
  intendedRecipientEmail: string | null;
};

export type FounderEmailBatch = {
  batchId: string;
  status: 'RUNNING' | 'COMPLETED';
  total: number;
  processed: number;
  successful: number;
  failed: number;
  skipped: number;
  unknown: number;
  notAttempted: number;
  results: FounderEmailSendResult[];
};

export type PersonalizationEvidence = {
  candidateFact: string;
  founderCompanyFact: string;
  relevance: string;
  sourceUrl: string | null;
  supportStatus: 'DIRECTLY_SUPPORTED' | 'UNAVAILABLE' | string;
};
