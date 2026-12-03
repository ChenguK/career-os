import {lazy, Suspense} from "react";
import {
  Navigate,
  Route,
  Routes,
} from "react-router-dom";

import AppLayout from "./app/components/AppLayout";
import NotFoundPage from "./app/pages/NotFoundPage";
const DashboardPage = lazy(() => import("./features/dashboard/pages/DashboardPage"));
const ApplicationsPage = lazy(() => import("./features/applications/pages/ApplicationsPage"));
const CompaniesPage = lazy(() => import("./features/companies/pages/CompaniesPage"));
const JobsPage = lazy(() => import("./features/jobs/pages/JobsPage"));
const ApplicantProfilePage = lazy(() => import("./features/profile/pages/ApplicantProfilePage"));
const CareerMaterialsPage = lazy(() => import("./features/profile/pages/CareerMaterialsPage"));
const QuestionsPage = lazy(() => import("./features/questions/QuestionsPage"));
const HumanReviewControllerPage = lazy(() => import("./features/applications/pages/HumanReviewControllerPage"));

export default function App() {
  return (
    <Suspense fallback={<p role="status">Loading CareerOS…</p>}>
    <Routes>
      <Route path="human-review-controller" element={<HumanReviewControllerPage />} />
      <Route element={<AppLayout />}>
        <Route
          index
          element={
            <Navigate
              to="/dashboard"
              replace
            />
          }
        />

        <Route
          path="dashboard"
          element={<DashboardPage />}
        />

        <Route
          path="applications"
          element={<ApplicationsPage />}
        />

        <Route
          path="jobs"
          element={<JobsPage />}
        />

        <Route
          path="companies"
          element={<CompaniesPage />}
        />

        <Route
          path="profile"
          element={<ApplicantProfilePage />}
        />

        <Route
          path="materials"
          element={<CareerMaterialsPage />}
        />

        <Route
          path="approved-answers"
          element={<Navigate to="/questions" replace />}
        />
        <Route path="questions" element={<QuestionsPage />} />

        <Route
          path="*"
          element={<NotFoundPage />}
        />
      </Route>
    </Routes>
    </Suspense>
  );
}
