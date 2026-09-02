import {
  Navigate,
  Route,
  Routes,
} from "react-router-dom";

import AppLayout from "./app/components/AppLayout";
import NotFoundPage from "./app/pages/NotFoundPage";
import DashboardPage from "./features/dashboard/pages/DashboardPage";
import ApplicationsPage from "./features/applications/pages/ApplicationsPage";
import CompaniesPage from "./features/companies/pages/CompaniesPage";
import JobsPage from "./features/jobs/pages/JobsPage";
import ApplicantProfilePage from "./features/profile/pages/ApplicantProfilePage";
import CareerMaterialsPage from "./features/profile/pages/CareerMaterialsPage";
import QuestionsPage from "./features/questions/QuestionsPage";
import HumanReviewControllerPage from "./features/applications/pages/HumanReviewControllerPage";

export default function App() {
  return (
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
  );
}
