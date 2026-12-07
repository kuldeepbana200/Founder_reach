package com.proofr.founderreach.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "candidate_profile")
public class CandidateProfile {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    @Column(columnDefinition = "text")
    private String education;

    @Column(name = "institution_name", length = 240)
    private String institutionName;

    @Column(length = 120)
    private String degree;

    @Column(name = "field_of_study", length = 160)
    private String fieldOfStudy;

    @Column(name = "graduation_year")
    private Integer graduationYear;

    @Column(name = "education_grade", length = 80)
    private String educationGrade;

    @Column(name = "education_location", length = 200)
    private String educationLocation;

    @Column(columnDefinition = "text")
    private String projects;

    @Column(name = "education_records", columnDefinition = "text")
    private String educationRecords;

    @Column(name = "legacy_experience", columnDefinition = "text")
    private String legacyExperience;

    @Column(name = "legacy_education", columnDefinition = "text")
    private String legacyEducation;

    @Column(columnDefinition = "text")
    private String experience;

    @Column(columnDefinition = "text")
    private String skills;

    @Column(columnDefinition = "text")
    private String interests;

    @Column(name = "preferred_roles", columnDefinition = "text")
    private String preferredRoles;

    @Column(name = "preferred_locations", columnDefinition = "text")
    private String preferredLocations;

    @Column(name = "user_id")
    private UUID userId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected CandidateProfile() {}

    public void update(String displayName, String institutionName, String degree, String fieldOfStudy,
                       Integer graduationYear, String educationGrade, String educationLocation,
                       String experience, String skills, String interests, String preferredRoles,
                       String preferredLocations) {
        this.displayName = displayName.trim();
        this.institutionName = institutionName.trim();
        this.degree = degree.trim();
        this.fieldOfStudy = fieldOfStudy.trim();
        this.graduationYear = graduationYear;
        if (educationGrade != null)
            this.educationGrade = educationGrade.trim();
        if (educationLocation != null)
            this.educationLocation = educationLocation.trim();
        this.education = String.join(" · ", degree, fieldOfStudy, institutionName);
        this.experience = experience;
        this.skills = skills;
        this.interests = interests;
        this.preferredRoles = preferredRoles;
        this.preferredLocations = preferredLocations;
    }

    public void updateSupplementalProfileData(String projects, String educationRecords) {
        if (projects != null)
            this.projects = projects;
        if (educationRecords != null)
            this.educationRecords = educationRecords;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getDisplayName() { return displayName; }
    public String getEducation() { return education; }
    public String getInstitutionName() { return institutionName; }
    public String getDegree() { return degree; }
    public String getFieldOfStudy() { return fieldOfStudy; }
    public Integer getGraduationYear() { return graduationYear; }
    public String getEducationGrade() { return educationGrade; }
    public String getEducationLocation() { return educationLocation; }
    public String getProjects() { return projects; }
    public String getEducationRecords() { return educationRecords; }
    public String getLegacyExperience() { return legacyExperience; }
    public String getLegacyEducation() { return legacyEducation; }
    public String getExperience() { return experience; }
    public String getSkills() { return skills; }
    public String getInterests() { return interests; }
    public String getPreferredRoles() { return preferredRoles; }
    public String getPreferredLocations() { return preferredLocations; }
}
