import { useState, useEffect } from "react";
import { useParams, Link } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useJobsData } from "../contexts/JobsDataContext";
import * as jobApplicationService from "../services/jobApplicationService";
import ApplicationTimeline from "../components/ApplicationTimeline";

const FILTER_TABS = [
  { key: "all", label: "ALL" },
  { key: "pending", label: "PENDING" },
  { key: "inreview", label: "IN_REVIEW" },
  { key: "interview", label: "INTERVIEW" },
  { key: "hired", label: "HIRED" },
  { key: "rejected", label: "REJECTED" },
];

const STATUS_COLOR_MAP = {
  PENDING: "bg-blue-100 text-blue-800 border-blue-200",
  IN_REVIEW: "bg-yellow-100 text-yellow-800 border-yellow-200",
  INTERVIEW: "bg-purple-100 text-purple-800 border-purple-200",
  REJECTED: "bg-red-100 text-red-800 border-red-200",
  HIRED: "bg-green-100 text-green-800 border-green-200",
};

const byteArrayToBase64 = (byteArray) => {
  if (!byteArray) return null;
  if (typeof byteArray === "string") return byteArray;
  if (!Array.isArray(byteArray) || byteArray.length === 0) return null;

  try {
    // Java bytes are signed (-128 to 127), convert to unsigned (0 to 255)
    const bytes = new Uint8Array(byteArray.map((b) => b & 0xff));
    let binary = "";
    for (let i = 0; i < bytes.byteLength; i++) {
      binary += String.fromCharCode(bytes[i]);
    }
    return btoa(binary);
  } catch (error) {
    console.error("[JobApplicants] Error converting byte array:", error);
    return null;
  }
};

const toDataUrl = (value, mimeType, fallbackMime) => {
  const base64String = byteArrayToBase64(value);
  if (!base64String) return null;
  if (base64String.startsWith("data:")) return base64String;
  return `data:${mimeType || fallbackMime};base64,${base64String}`;
};

const buildApplicantMedia = (profile) => ({
  resume: toDataUrl(profile?.resume, profile?.resumeType, "application/pdf"),
  profileImage: toDataUrl(
    profile?.profilePicture,
    profile?.profilePictureType,
    "image/jpeg"
  ),
});

const buildApplicantProfile = (app, profile) => ({
  name: app.userName,
  email: app.userEmail,
  title: profile?.jobTitle || "Not specified",
  phone: app.userMobileNumber || "Not provided",
  location: profile?.location || "Not specified",
  bio: profile?.professionalBio || "No bio available",
  experience: profile?.experienceLevel || "No experience provided",
  ...buildApplicantMedia(profile),
  portfolio: profile?.portfolioWebsite || null,
  coverLetter: app.coverLetter || null,
  notes: app.notes || "",
  appliedAt: app.appliedAt,
  status: app.status || "PENDING",
});

const transformApplication = (app) => ({
  applicationId: app.id,
  applicant: buildApplicantProfile(app, app.userProfile),
});

const getTimeAgo = (dateString) => {
  const diffInHours = Math.floor(
    (new Date() - new Date(dateString)) / (1000 * 60 * 60)
  );
  if (diffInHours < 24) return `${diffInHours}h ago`;
  return `${Math.floor(diffInHours / 24)}d ago`;
};

const getStatusColor = (status) =>
  STATUS_COLOR_MAP[status] || "bg-gray-100 text-gray-800 border-gray-200";

const getStatusCounts = (applications) => ({
  all: applications.length,
  pending: applications.filter((app) => app.applicant.status === "PENDING")
    .length,
  inreview: applications.filter((app) => app.applicant.status === "IN_REVIEW")
    .length,
  interview: applications.filter((app) => app.applicant.status === "INTERVIEW")
    .length,
  hired: applications.filter((app) => app.applicant.status === "HIRED").length,
  rejected: applications.filter((app) => app.applicant.status === "REJECTED")
    .length,
});

const openResumePdf = (base64Data, applicantName) => {
  try {
    if (!base64Data || !base64Data.startsWith("data:application/pdf;base64,")) {
      alert("Resume file is not available or in an invalid format.");
      return;
    }

    const binaryString = atob(base64Data.split(",")[1]);
    const bytes = new Uint8Array(binaryString.length);
    for (let i = 0; i < binaryString.length; i++) {
      bytes[i] = binaryString.charCodeAt(i);
    }

    const blob = new Blob([bytes], { type: "application/pdf" });
    const blobUrl = URL.createObjectURL(blob);
    const newTab = window.open(blobUrl, "_blank");
    if (newTab) {
      newTab.focus();
      setTimeout(() => URL.revokeObjectURL(blobUrl), 10000);
      return;
    }

    const downloadLink = document.createElement("a");
    downloadLink.href = blobUrl;
    downloadLink.download = `${applicantName.replace(/\s+/g, "_")}_Resume.pdf`;
    downloadLink.click();
    URL.revokeObjectURL(blobUrl);
  } catch (error) {
    console.error("Error opening resume:", error);
    alert(
      "Sorry, there was an error opening the resume. The file may be corrupted or in an unsupported format."
    );
  }
};

const ApplicantsNotification = ({ notification }) => {
  if (!notification) return null;
  const isSuccess = notification.type === "success";
  return (
    <div
      className={`mb-6 p-4 rounded-xl border ${
        isSuccess
          ? "bg-green-50 border-green-200 text-green-800"
          : "bg-red-50 border-red-200 text-red-800"
      }`}
    >
      <div className="flex items-center">
        <svg
          className="w-5 h-5 mr-2"
          fill="none"
          stroke="currentColor"
          viewBox="0 0 24 24"
        >
          <path
            strokeLinecap="round"
            strokeLinejoin="round"
            strokeWidth={2}
            d={
              isSuccess
                ? "M5 13l4 4L19 7"
                : "M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-2.5L12.732 4.5c-.77-.833-2.186-.833-2.954 0L2.857 16.5c-.77.833.192 2.5 1.732 2.5z"
            }
          />
        </svg>
        {notification.message}
      </div>
    </div>
  );
};

const ApplicantCard = ({
  application,
  statusValue,
  noteValue,
  isExpanded,
  timelineVersion,
  onStatusChange,
  onNoteChange,
  onUpdate,
  onContact,
  onViewProfile,
  onToggleTimeline,
}) => {
  const { applicationId, applicant } = application;
  const statusId = `applicant-status-${applicationId}`;
  const notesId = `applicant-notes-${applicationId}`;

  return (
    <div className="bg-white/80 dark:bg-gray-800/80 backdrop-blur-lg rounded-3xl shadow-lg border border-white/20 dark:border-gray-700/20 p-8 hover:shadow-xl transition-all duration-300">
      <div className="flex flex-col lg:flex-row lg:items-start lg:justify-between">
        <div className="flex-1">
          <div className="flex items-start justify-between mb-4">
            <div className="flex items-start space-x-4">
              <div className="w-12 h-12 bg-gradient-to-br from-primary-600 to-purple-600 dark:from-primary-500 dark:to-purple-500 rounded-full flex items-center justify-center">
                <span className="text-white font-bold text-lg">
                  {applicant.name.charAt(0).toUpperCase()}
                </span>
              </div>
              <div>
                <h3 className="text-xl font-bold text-gray-900 dark:text-gray-100 mb-1">
                  {applicant.name}
                </h3>
                <p className="text-gray-600 dark:text-gray-400 mb-2">
                  {applicant.title}
                </p>
                <p className="text-sm text-gray-500 dark:text-gray-500 mb-3">
                  {applicant.email}
                </p>
                <div className="text-sm text-gray-500 dark:text-gray-500">
                  Applied {getTimeAgo(applicant.appliedAt)}
                </div>
              </div>
            </div>
          </div>

          <div className="flex items-center space-x-3 mb-4">
            <span
              className={`px-3 py-1 rounded-full text-sm font-medium border ${getStatusColor(applicant.status)}`}
            >
              {applicant.status}
            </span>
          </div>
        </div>

        <div className="lg:ml-8 lg:text-right">
          <div className="mb-4 space-y-3">
            <div>
              <label
                htmlFor={statusId}
                className="block text-sm font-semibold text-gray-700 dark:text-gray-300 mb-2"
              >
                Status
              </label>
              <select
                id={statusId}
                value={statusValue}
                onChange={(e) => onStatusChange(applicationId, e.target.value)}
                className="w-full px-4 py-2 bg-white dark:bg-gray-700 border border-gray-300 dark:border-gray-600 text-gray-900 dark:text-gray-100 rounded-xl focus:ring-2 focus:ring-primary-500 focus:border-transparent transition-all duration-300 outline-none"
              >
                <option value="PENDING">PENDING</option>
                <option value="IN_REVIEW">IN_REVIEW</option>
                <option value="INTERVIEW">INTERVIEW</option>
                <option value="HIRED">HIRED</option>
                <option value="REJECTED">REJECTED</option>
              </select>
            </div>

            <div>
              <label
                htmlFor={notesId}
                className="block text-sm font-semibold text-gray-700 dark:text-gray-300 mb-2"
              >
                Notes
              </label>
              <textarea
                id={notesId}
                value={noteValue}
                onChange={(e) => onNoteChange(applicationId, e.target.value)}
                placeholder="Add notes about this applicant..."
                rows="3"
                className="w-full px-4 py-2 bg-white dark:bg-gray-700 border border-gray-300 dark:border-gray-600 text-gray-900 dark:text-gray-100 rounded-xl focus:ring-2 focus:ring-primary-500 focus:border-transparent transition-all duration-300 outline-none resize-none"
              />
            </div>

            <button
              onClick={() => onUpdate(applicationId)}
              className="w-full px-4 py-2 bg-green-600 dark:bg-green-700 text-white rounded-xl hover:bg-green-700 dark:hover:bg-green-600 transition-colors font-semibold"
            >
              Update
            </button>
          </div>

          <div className="flex flex-col gap-2">
            <button
              onClick={() => onContact(applicant)}
              className="px-6 py-2 bg-primary-600 dark:bg-primary-700 text-white rounded-xl hover:bg-primary-700 dark:hover:bg-primary-600 transition-colors font-semibold text-center"
            >
              Contact Applicant
            </button>

            <button
              onClick={() => onViewProfile(applicant)}
              className="px-6 py-2 border border-primary-600 dark:border-primary-500 text-primary-600 dark:text-primary-400 rounded-xl hover:bg-primary-50 dark:hover:bg-primary-900/20 transition-colors font-semibold"
            >
              View Profile
            </button>

            <button
              type="button"
              aria-expanded={isExpanded}
              aria-controls={`employer-timeline-${applicationId}`}
              onClick={() => onToggleTimeline(applicationId)}
              className="px-6 py-2 border border-gray-300 dark:border-gray-600 bg-white dark:bg-gray-800 text-gray-700 dark:text-gray-200 rounded-xl hover:bg-gray-100 dark:hover:bg-gray-700 transition-colors font-semibold"
            >
              {isExpanded ? "Hide Timeline" : "View Timeline"}
            </button>
          </div>
        </div>
      </div>
      {isExpanded && (
        <div id={`employer-timeline-${applicationId}`} className="mt-6">
          <ApplicationTimeline
            applicationId={applicationId}
            viewerRole="employer"
            currentStatus={applicant.status}
            refreshKey={timelineVersion}
          />
        </div>
      )}
    </div>
  );
};

const ContactModal = ({ applicant, jobTitle, onClose }) => (
  <div
    className="fixed inset-0 bg-black bg-opacity-50 dark:bg-black dark:bg-opacity-70 flex items-center justify-center p-4"
    style={{ zIndex: 10000 }}
    role="presentation"
    onClick={onClose}
  >
    <div
      className="bg-white dark:bg-gray-800 rounded-3xl shadow-2xl max-w-md w-full p-8"
      role="presentation"
      onClick={(e) => e.stopPropagation()}
    >
      <div className="text-center mb-6">
        <div className="w-16 h-16 bg-gradient-to-br from-primary-600 to-purple-600 dark:from-primary-500 dark:to-purple-500 rounded-full flex items-center justify-center mx-auto mb-4">
          <span className="text-white font-bold text-2xl">
            {applicant.name.charAt(0).toUpperCase()}
          </span>
        </div>
        <h3 className="text-2xl font-bold text-gray-900 dark:text-gray-100 mb-2">
          {applicant.name}
        </h3>
        <p className="text-gray-600 dark:text-gray-400">{applicant.title}</p>
      </div>

      <div className="space-y-4">
        <div className="flex items-center justify-between p-4 bg-gray-50 dark:bg-gray-700/50 rounded-xl">
          <div>
            <div className="text-sm font-semibold text-gray-700 dark:text-gray-300">
              Email
            </div>
            <div className="text-gray-900 dark:text-gray-100">
              {applicant.email}
            </div>
          </div>
          <a
            href={`mailto:${applicant.email}?subject=Regarding your application for ${jobTitle}`}
            className="px-4 py-2 bg-primary-600 dark:bg-primary-700 text-white rounded-lg hover:bg-primary-700 dark:hover:bg-primary-600 transition-colors text-sm font-semibold"
          >
            Send Email
          </a>
        </div>

        <div className="flex items-center justify-between p-4 bg-gray-50 dark:bg-gray-700/50 rounded-xl">
          <div>
            <div className="text-sm font-semibold text-gray-700 dark:text-gray-300">
              Phone
            </div>
            <div className="text-gray-900 dark:text-gray-100">
              {applicant.phone}
            </div>
          </div>
          <a
            href={`tel:${applicant.phone}`}
            className="px-4 py-2 border border-primary-600 dark:border-primary-500 text-primary-600 dark:text-primary-400 rounded-lg hover:bg-primary-50 dark:hover:bg-primary-900/20 transition-colors text-sm font-semibold"
          >
            Call Now
          </a>
        </div>
      </div>

      <div className="mt-8 flex justify-center">
        <button
          onClick={onClose}
          className="px-6 py-2 bg-gray-200 dark:bg-gray-700 text-gray-700 dark:text-gray-300 rounded-xl hover:bg-gray-300 dark:hover:bg-gray-600 transition-colors font-semibold"
        >
          Close
        </button>
      </div>
    </div>
  </div>
);

const ResumeSection = ({ applicant }) => (
  <div>
    <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-3">
      Resume
    </h4>
    {applicant.resume ? (
      <div className="border border-gray-200 dark:border-gray-700 rounded-xl p-4 bg-gray-50 dark:bg-gray-700/50">
        <div className="flex items-center justify-between">
          <div className="flex items-center">
            <div className="text-red-500 mr-3">
              <svg className="w-8 h-8" fill="currentColor" viewBox="0 0 20 20">
                <path
                  fillRule="evenodd"
                  d="M4 4a2 2 0 012-2h4.586A2 2 0 0112 2.586L15.414 6A2 2 0 0116 7.414V16a2 2 0 01-2 2H6a2 2 0 01-2-2V4zm2 6a1 1 0 011-1h6a1 1 0 110 2H7a1 1 0 01-1-1zm1 3a1 1 0 100 2h6a1 1 0 100-2H7z"
                  clipRule="evenodd"
                />
              </svg>
            </div>
            <div>
              <div className="font-medium text-gray-900 dark:text-gray-100">
                {applicant.name.replace(/\s+/g, "_")}_Resume.pdf
              </div>
              <div className="text-sm text-gray-600 dark:text-gray-400">
                Click to view or download resume
              </div>
            </div>
          </div>
          <button
            onClick={() => openResumePdf(applicant.resume, applicant.name)}
            className="px-4 py-2 bg-primary-600 dark:bg-primary-700 text-white rounded-lg hover:bg-primary-700 dark:hover:bg-primary-600 transition-colors font-semibold text-sm"
          >
            View Resume
          </button>
        </div>
      </div>
    ) : (
      <div className="border border-gray-200 dark:border-gray-700 rounded-xl p-4 bg-gray-50 dark:bg-gray-700/50">
        <div className="flex items-center justify-between">
          <div className="flex items-center">
            <div className="text-gray-400 dark:text-gray-500 mr-3">
              <svg className="w-8 h-8" fill="currentColor" viewBox="0 0 20 20">
                <path
                  fillRule="evenodd"
                  d="M4 4a2 2 0 012-2h4.586A2 2 0 0112 2.586L15.414 6A2 2 0 0116 7.414V16a2 2 0 01-2 2H6a2 2 0 01-2-2V4zm2 6a1 1 0 011-1h6a1 1 0 110 2H7a1 1 0 01-1-1zm1 3a1 1 0 100 2h6a1 1 0 100-2H7z"
                  clipRule="evenodd"
                />
              </svg>
            </div>
            <div className="flex-1">
              <div className="font-medium text-gray-500 dark:text-gray-400">
                No resume uploaded
              </div>
              <div className="text-sm text-gray-400 dark:text-gray-500">
                Candidate has not provided a resume yet
              </div>
            </div>
          </div>
          <div className="text-sm text-gray-400 bg-blue-50 dark:bg-blue-900/20 px-3 py-2 rounded-lg">
            <div className="font-medium text-blue-800 dark:text-blue-300 mb-1">
              To test resume viewing:
            </div>
            <div className="text-blue-700 dark:text-blue-400">
              The test user &quot;Alex Brown&quot; has a sample PDF resume.
              <br />
              1. Apply for a job as Alex Brown
              <br />
              2. Login as employer to see the resume
              <br />
              3. Click &quot;View Resume&quot; to test the functionality
            </div>
          </div>
        </div>
      </div>
    )}
  </div>
);

const ApplicantHistorySections = ({ applicant }) => (
  <>
    {applicant.workHistory && applicant.workHistory.length > 0 && (
      <div>
        <h4 className="text-lg font-semibold text-gray-900 mb-3">
          Work Experience
        </h4>
        <div className="space-y-4">
          {applicant.workHistory.map((work, index) => (
            <div
              key={index}
              className="border-l-4 border-primary-200 pl-4 pb-4"
            >
              <div className="flex justify-between items-start mb-2">
                <div>
                  <h5 className="font-semibold text-gray-900">
                    {work.position}
                  </h5>
                  <p className="text-primary-600 font-medium">{work.company}</p>
                </div>
                <span className="text-sm text-gray-500">
                  {work.startDate} - {work.current ? "Present" : work.endDate}
                </span>
              </div>
              {work.description && (
                <p className="text-gray-700 text-sm">{work.description}</p>
              )}
            </div>
          ))}
        </div>
      </div>
    )}

    {applicant.education && applicant.education.length > 0 && (
      <div>
        <h4 className="text-lg font-semibold text-gray-900 mb-3">Education</h4>
        <div className="space-y-4">
          {applicant.education.map((edu, index) => (
            <div key={index} className="border-l-4 border-green-200 pl-4 pb-4">
              <div className="flex justify-between items-start mb-2">
                <div>
                  <h5 className="font-semibold text-gray-900">{edu.degree}</h5>
                  <p className="text-green-600 font-medium">
                    {edu.institution}
                  </p>
                </div>
                <span className="text-sm text-gray-500">{edu.year}</span>
              </div>
              {edu.description && (
                <p className="text-gray-700 text-sm">{edu.description}</p>
              )}
            </div>
          ))}
        </div>
      </div>
    )}
  </>
);

const ProfileModal = ({ applicant, jobTitle, onClose }) => (
  <div
    className="fixed inset-0 bg-black bg-opacity-75 dark:bg-black dark:bg-opacity-85 flex items-center justify-center p-4"
    style={{ zIndex: 10000 }}
    role="presentation"
    onClick={onClose}
  >
    <div
      className="bg-white dark:bg-gray-800 rounded-3xl shadow-2xl max-w-5xl w-full max-h-[90vh] overflow-hidden relative"
      role="presentation"
      onClick={(e) => e.stopPropagation()}
    >
      <button
        onClick={onClose}
        aria-label="Close profile modal"
        className="absolute top-4 right-4 z-10 p-2 rounded-full bg-gray-100 dark:bg-gray-700 hover:bg-gray-200 dark:hover:bg-gray-600 transition-colors"
      >
        <svg
          className="w-6 h-6 text-gray-600 dark:text-gray-300"
          fill="none"
          stroke="currentColor"
          viewBox="0 0 24 24"
        >
          <path
            strokeLinecap="round"
            strokeLinejoin="round"
            strokeWidth={2}
            d="M6 18L18 6M6 6l12 12"
          />
        </svg>
      </button>

      <div className="p-8 overflow-y-auto max-h-[85vh]">
        <div className="text-center mb-8">
          <div className="w-24 h-24 rounded-full overflow-hidden border-4 border-white dark:border-gray-700 shadow-lg mx-auto mb-4">
            {applicant.profileImage ? (
              <img
                src={applicant.profileImage}
                alt={applicant.name}
                className="w-full h-full object-cover"
                onError={(e) => {
                  e.target.style.display = "none";
                  e.target.nextSibling.style.display = "flex";
                }}
              />
            ) : null}
            <div
              className={`w-full h-full bg-gradient-to-br from-primary-600 to-purple-600 dark:from-primary-500 dark:to-purple-500 flex items-center justify-center ${
                applicant.profileImage ? "hidden" : ""
              }`}
            >
              <span className="text-white font-bold text-3xl">
                {applicant.name?.charAt(0).toUpperCase()}
              </span>
            </div>
          </div>
          <h3 className="text-3xl font-bold text-gray-900 dark:text-gray-100 mb-2">
            {applicant.name}
          </h3>
          <p className="text-xl text-primary-600 dark:text-primary-400 mb-2">
            {applicant.title}
          </p>
          <p className="text-gray-600 dark:text-gray-400">
            {applicant.location || "Location not provided"}
          </p>
        </div>

        <div className="space-y-6">
          <div>
            <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-2">
              About
            </h4>
            <p className="text-gray-700 dark:text-gray-300">{applicant.bio}</p>
          </div>

          {applicant.coverLetter && (
            <div>
              <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-2">
                Cover Letter
              </h4>
              <div className="bg-gray-50 dark:bg-gray-700/50 rounded-xl p-4">
                <p className="text-gray-700 dark:text-gray-300 whitespace-pre-wrap">
                  {applicant.coverLetter}
                </p>
              </div>
            </div>
          )}

          <div>
            <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-2">
              Experience
            </h4>
            <p className="text-gray-700 dark:text-gray-300">
              {applicant.experience}
            </p>
          </div>

          <ResumeSection applicant={applicant} />
          <ApplicantHistorySections applicant={applicant} />

          {applicant.portfolio && (
            <div>
              <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-2">
                Portfolio
              </h4>
              <a
                href={applicant.portfolio}
                target="_blank"
                rel="noopener noreferrer"
                className="text-primary-600 dark:text-primary-400 hover:text-primary-700 dark:hover:text-primary-300 font-medium inline-flex items-center"
              >
                {applicant.portfolio}
                <svg
                  className="w-4 h-4 ml-1"
                  fill="none"
                  stroke="currentColor"
                  viewBox="0 0 24 24"
                >
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14"
                  />
                </svg>
              </a>
            </div>
          )}

          {applicant.notes && (
            <div>
              <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-2">
                Your Notes
              </h4>
              <div className="bg-yellow-50 dark:bg-yellow-900/20 border border-yellow-200 dark:border-yellow-700 rounded-xl p-4">
                <p className="text-gray-700 dark:text-gray-300 whitespace-pre-wrap">
                  {applicant.notes}
                </p>
              </div>
            </div>
          )}

          <div className="bg-gray-50 dark:bg-gray-700/50 rounded-xl p-4">
            <h4 className="text-lg font-semibold text-gray-900 dark:text-gray-100 mb-3">
              Contact Information
            </h4>
            <div className="space-y-2">
              <div className="flex justify-between">
                <span className="text-gray-600 dark:text-gray-400">Email:</span>
                <span className="text-gray-900 dark:text-gray-100">
                  {applicant.email}
                </span>
              </div>
              <div className="flex justify-between">
                <span className="text-gray-600 dark:text-gray-400">Phone:</span>
                <span className="text-gray-900 dark:text-gray-100">
                  {applicant.phone}
                </span>
              </div>
            </div>
          </div>
        </div>

        <div className="mt-8 flex justify-center gap-3">
          <a
            href={`mailto:${applicant.email}?subject=Regarding your application for ${jobTitle}`}
            className="px-6 py-2 bg-primary-600 dark:bg-primary-700 text-white rounded-xl hover:bg-primary-700 dark:hover:bg-primary-600 transition-colors font-semibold"
          >
            Send Email
          </a>
          <button
            onClick={onClose}
            className="px-6 py-2 bg-gray-200 dark:bg-gray-700 text-gray-700 dark:text-gray-300 rounded-xl hover:bg-gray-300 dark:hover:bg-gray-600 transition-colors font-semibold"
          >
            Close
          </button>
        </div>
      </div>
    </div>
  </div>
);

const JobApplicants = () => {
  const { jobId } = useParams();
  const { getJobById } = useJobsData();
  const { isEmployer, isAuthenticated, isLoading: authLoading } = useAuth();
  const [applications, setApplications] = useState([]);
  const [job, setJob] = useState(null);
  const [filter, setFilter] = useState("all");
  const [notification, setNotification] = useState(null);
  const [selectedApplicant, setSelectedApplicant] = useState(null);
  const [showContactModal, setShowContactModal] = useState(false);
  const [showProfileModal, setShowProfileModal] = useState(false);
  const [loading, setLoading] = useState(true);
  const [applicationNotes, setApplicationNotes] = useState({});
  const [applicationStatuses, setApplicationStatuses] = useState({});
  const [expandedTimelines, setExpandedTimelines] = useState({});
  const [timelineVersions, setTimelineVersions] = useState({});

  const toggleTimeline = (applicationId) => {
    setExpandedTimelines((prev) => ({
      ...prev,
      [applicationId]: !prev[applicationId],
    }));
  };

  // Prevent body scroll and allow Escape key to close active modals
  useEffect(() => {
    const isModalOpen = showProfileModal || showContactModal;
    document.body.style.overflow = isModalOpen ? "hidden" : "";
    document.body.style.position = isModalOpen ? "fixed" : "";
    document.body.style.width = isModalOpen ? "100%" : "";

    const handleKeyDown = (event) => {
      if (event.key === "Escape" && isModalOpen) {
        setShowContactModal(false);
        setShowProfileModal(false);
      }
    };
    window.addEventListener("keydown", handleKeyDown);

    return () => {
      window.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = "";
      document.body.style.position = "";
      document.body.style.width = "";
    };
  }, [showProfileModal, showContactModal]);

  useEffect(() => {
    const loadJobAndApplications = async () => {
      if (!jobId || !isEmployer) {
        setLoading(false);
        return;
      }

      try {
        setLoading(true);

        // Get job details from JobsDataContext
        const foundJob = getJobById(jobId);
        setJob(foundJob);

        // Fetch applications from backend
        const applicationsData =
          await jobApplicationService.getApplicationsByJob(jobId);

        const transformedApplications =
          applicationsData.map(transformApplication);

        setApplications(transformedApplications);

        // Initialize notes and status state for each application
        const notesMap = {};
        const statusMap = {};
        transformedApplications.forEach((app) => {
          notesMap[app.applicationId] = app.applicant.notes || "";
          statusMap[app.applicationId] = app.applicant.status || "PENDING";
        });
        setApplicationNotes(notesMap);
        setApplicationStatuses(statusMap);
      } catch (error) {
        console.error("[JobApplicants] Error loading job applications:", error);
        showNotification("Failed to load applications", "error");
      } finally {
        setLoading(false);
      }
    };

    loadJobAndApplications();
  }, [jobId, isEmployer, getJobById]);

  const showNotification = (message, type = "success") => {
    setNotification({ message, type });
    setTimeout(() => setNotification(null), 3000);
  };

  const handleStatusAndNotesUpdate = async (applicationId) => {
    try {
      const notes = applicationNotes[applicationId] || "";
      const newStatus = applicationStatuses[applicationId];

      await jobApplicationService.updateApplicationStatus(
        applicationId,
        newStatus,
        notes
      );

      // Update local state only after successful backend update
      setApplications((prev) =>
        prev.map((app) =>
          app.applicationId === applicationId
            ? {
                ...app,
                applicant: {
                  ...app.applicant,
                  status: newStatus,
                  notes: notes,
                },
              }
            : app
        )
      );

      setExpandedTimelines((prev) => ({
        ...prev,
        [applicationId]: true,
      }));
      setTimelineVersions((prev) => ({
        ...prev,
        [applicationId]: (prev[applicationId] || 0) + 1,
      }));

      showNotification("Application updated successfully!");
    } catch (error) {
      console.error("Error updating application:", error);
      showNotification(
        error.response?.data?.message || "Failed to update application",
        "error"
      );
      // Revert status to original value on error
      setApplicationStatuses((prev) => ({
        ...prev,
        [applicationId]:
          applications.find((app) => app.applicationId === applicationId)
            ?.applicant.status || "PENDING",
      }));
    }
  };

  const handleStatusChange = (applicationId, nextStatus) => {
    setApplicationStatuses((prev) => ({
      ...prev,
      [applicationId]: nextStatus,
    }));
  };

  const handleNoteChange = (applicationId, nextNote) => {
    setApplicationNotes((prev) => ({
      ...prev,
      [applicationId]: nextNote,
    }));
  };

  const filteredApplications = applications.filter((app) => {
    if (filter === "all") return true;
    return app.applicant.status.toLowerCase().replace(" ", "") === filter;
  });

  const statusCounts = getStatusCounts(applications);

  // Show loading state while auth is initializing
  if (authLoading) {
    return (
      <div className="min-h-[calc(100vh-5rem)] bg-gradient-to-br from-gray-50 via-white to-primary-50 dark:from-gray-900 dark:via-gray-800 dark:to-gray-900 flex items-center justify-center">
        <div className="text-center">
          <div className="w-16 h-16 border-4 border-primary-200 border-t-primary-600 rounded-full animate-spin mx-auto mb-4"></div>
          <p className="text-gray-600 dark:text-gray-400">Loading...</p>
        </div>
      </div>
    );
  }

  if (!isAuthenticated || !isEmployer) {
    return (
      <div className="min-h-[calc(100vh-5rem)] bg-gradient-to-br from-gray-50 via-white to-primary-50 flex items-center justify-center px-4 py-12 relative">
        <div className="text-center">
          <div className="text-6xl mb-6">🚫</div>
          <h2 className="text-2xl font-bold text-gray-900 mb-4">
            {!isAuthenticated ? "Please Log In" : "Access Denied"}
          </h2>
          <p className="text-gray-600 mb-6">
            {!isAuthenticated
              ? "You need to be logged in to view job applicants."
              : "This page is only available for employers."}
          </p>
          <Link
            to="/"
            className="inline-flex items-center px-6 py-3 bg-primary-600 text-white rounded-xl font-semibold hover:bg-primary-700 transition-colors"
          >
            Go Home
          </Link>
        </div>
      </div>
    );
  }

  if (loading) {
    return (
      <div className="min-h-[calc(100vh-5rem)] bg-gradient-to-br from-gray-50 via-white to-primary-50 dark:from-gray-900 dark:via-gray-800 dark:to-gray-900 flex items-center justify-center">
        <div className="text-center">
          <div className="w-16 h-16 border-4 border-primary-200 border-t-primary-600 rounded-full animate-spin mx-auto mb-4"></div>
          <p className="text-gray-600 dark:text-gray-400">
            Loading applicants...
          </p>
        </div>
      </div>
    );
  }

  if (!job) {
    return (
      <div className="min-h-[calc(100vh-5rem)] bg-gradient-to-br from-gray-50 via-white to-primary-50 flex items-center justify-center px-4 py-12 relative">
        <div className="text-center">
          <div className="text-6xl mb-6">❓</div>
          <h2 className="text-2xl font-bold text-gray-900 mb-4">
            Job Not Found
          </h2>
          <p className="text-gray-600 mb-6">
            The job you&apos;re looking for doesn&apos;t exist or you don&apos;t
            have permission to view it.
          </p>
          <Link
            to="/employer/jobs"
            className="inline-flex items-center px-6 py-3 bg-primary-600 text-white rounded-xl font-semibold hover:bg-primary-700 transition-colors"
          >
            Back to My Jobs
          </Link>
        </div>
      </div>
    );
  }

  return (
    <>
      <div className="min-h-[calc(100vh-5rem)] bg-gradient-to-br from-gray-50 via-white to-primary-50 dark:from-gray-900 dark:via-gray-800 dark:to-gray-900 py-12 relative">
        {/* Background Elements */}
        <div className="absolute inset-0 overflow-hidden">
          <div className="absolute top-1/4 right-1/4 w-96 h-96 bg-gradient-to-br from-purple-200/30 to-primary-200/30 dark:from-purple-900/20 dark:to-primary-900/20 rounded-full blur-3xl"></div>
          <div className="absolute bottom-1/4 left-1/4 w-80 h-80 bg-gradient-to-tl from-blue-200/30 to-purple-200/30 dark:from-blue-900/20 dark:to-purple-900/20 rounded-full blur-3xl"></div>
        </div>

        <div className="relative z-10 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
          {/* Header */}
          <div className="mb-8">
            <Link
              to="/employer/jobs"
              className="text-primary-600 dark:text-primary-400 hover:text-primary-700 dark:hover:text-primary-300 font-medium mb-4 inline-flex items-center"
            >
              <svg
                className="w-4 h-4 mr-2"
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
              >
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth={2}
                  d="M15 19l-7-7 7-7"
                />
              </svg>
              Back to My Jobs
            </Link>
            <h1 className="text-4xl font-black bg-gradient-to-r from-primary-600 via-purple-600 to-primary-800 dark:from-primary-400 dark:via-purple-400 dark:to-primary-300 bg-clip-text text-transparent mb-2">
              Job Applicants
            </h1>
            <p className="text-gray-600 dark:text-gray-400 mb-4">
              {job.title} at {job.company}
            </p>
            <div className="flex flex-wrap items-center text-gray-600 dark:text-gray-400 space-x-4">
              <span className="flex items-center">
                <svg
                  className="w-4 h-4 mr-1"
                  fill="none"
                  stroke="currentColor"
                  viewBox="0 0 24 24"
                >
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M17.657 16.657L13.414 20.9a1.998 1.998 0 01-2.827 0l-4.244-4.243a8 8 0 1111.314 0z"
                  />
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M15 11a3 3 0 11-6 0 3 3 0 016 0z"
                  />
                </svg>
                {job.location}
              </span>
              <span>•</span>
              <span>{job.jobType}</span>
              <span>•</span>
              <span>Posted {getTimeAgo(job.postedDate)}</span>
            </div>
          </div>

          <ApplicantsNotification notification={notification} />

          <div className="mb-8">
            <div className="flex flex-wrap gap-2">
              {FILTER_TABS.map(({ key, label }) => (
                <button
                  key={key}
                  onClick={() => setFilter(key)}
                  className={`px-4 py-2 rounded-xl font-medium transition-colors ${
                    filter === key
                      ? "bg-primary-600 dark:bg-primary-700 text-white"
                      : "bg-white/80 dark:bg-gray-800/80 text-gray-700 dark:text-gray-300 hover:bg-gray-100 dark:hover:bg-gray-700"
                  } border border-white/20 dark:border-gray-700/20`}
                >
                  {label} ({statusCounts[key]})
                </button>
              ))}
            </div>
          </div>

          {applications.length === 0 ? (
            <div className="bg-white/80 dark:bg-gray-800/80 backdrop-blur-lg rounded-3xl shadow-lg border border-white/20 dark:border-gray-700/20 p-12 text-center">
              <div className="text-6xl mb-6">📭</div>
              <h3 className="text-2xl font-bold text-gray-900 dark:text-gray-100 mb-4">
                No Applications Yet
              </h3>
              <p className="text-gray-600 dark:text-gray-400 mb-8 max-w-md mx-auto">
                Your job posting is live! Applications will appear here once
                candidates start applying for this position.
              </p>
              <Link
                to={`/jobs/${job.id}`}
                className="inline-flex items-center px-6 py-3 bg-primary-600 dark:bg-primary-700 text-white rounded-xl font-semibold hover:bg-primary-700 dark:hover:bg-primary-600 transition-colors"
              >
                View Job Posting
                <svg
                  className="w-4 h-4 ml-2"
                  fill="none"
                  stroke="currentColor"
                  viewBox="0 0 24 24"
                >
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14"
                  />
                </svg>
              </Link>
            </div>
          ) : filteredApplications.length === 0 ? (
            <div className="bg-white/80 dark:bg-gray-800/80 backdrop-blur-lg rounded-3xl shadow-lg border border-white/20 dark:border-gray-700/20 p-12 text-center">
              <div className="text-6xl mb-6">🔍</div>
              <h3 className="text-2xl font-bold text-gray-900 dark:text-gray-100 mb-4">
                No Applications Found
              </h3>
              <p className="text-gray-600 dark:text-gray-400">
                No applications match the selected filter.
              </p>
            </div>
          ) : (
            <div className="grid grid-cols-1 gap-6">
              {[...filteredApplications]
                .sort(
                  (a, b) =>
                    new Date(b.applicant.appliedAt) -
                    new Date(a.applicant.appliedAt)
                )
                .map((application) => (
                  <ApplicantCard
                    key={application.applicationId}
                    application={application}
                    statusValue={
                      applicationStatuses[application.applicationId] ||
                      application.applicant.status
                    }
                    noteValue={
                      applicationNotes[application.applicationId] || ""
                    }
                    isExpanded={Boolean(
                      expandedTimelines[application.applicationId]
                    )}
                    timelineVersion={
                      timelineVersions[application.applicationId] || 0
                    }
                    onStatusChange={handleStatusChange}
                    onNoteChange={handleNoteChange}
                    onUpdate={handleStatusAndNotesUpdate}
                    onContact={(applicant) => {
                      setSelectedApplicant(applicant);
                      setShowContactModal(true);
                    }}
                    onViewProfile={(applicant) => {
                      setSelectedApplicant(applicant);
                      setShowProfileModal(true);
                    }}
                    onToggleTimeline={toggleTimeline}
                  />
                ))}
            </div>
          )}

          {showContactModal && selectedApplicant && (
            <ContactModal
              applicant={selectedApplicant}
              jobTitle={job.title}
              onClose={() => setShowContactModal(false)}
            />
          )}
        </div>
      </div>

      {showProfileModal && selectedApplicant && (
        <ProfileModal
          applicant={selectedApplicant}
          jobTitle={job.title}
          onClose={() => setShowProfileModal(false)}
        />
      )}
    </>
  );
};

export default JobApplicants;
