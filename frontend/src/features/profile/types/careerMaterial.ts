export interface CareerMaterial {
  fileAvailable?: boolean;
  routing?: {
    primaryFamily: string | null;
    additionalFamilies: string[];
    specialties: string[];
    titles: string[];
    current: boolean;
  } | null;
  id: number;
  applicantProfileId: number;
  materialType: "RESUME";
  displayName: string;
  originalFilename: string;
  mimeType: string;
  fileSize: number;
  active: boolean;
  notes: string | null;
  targetJobFamily: string | null;
  targetSeniority: string | null;
  versionLabel: string | null;
  profileDefault: boolean;
  createdAt: string;
  updatedAt: string;
}
