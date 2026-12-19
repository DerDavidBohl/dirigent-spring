export interface DeploymentState {
  name: string;
  state: string;
  message: string | null;
  source: string;
}

export interface DeploymentUpdate {
  deploymentName: string;
  service: string;
  image: string;
  digest?: string | null;
  version?: string | null;
  isRunning: boolean;
  status: 'DISCOVERED' | 'PULLING' | 'APPLY_QUEUED' | 'PULLED' | 'PULL_FAILED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';
  message: string | null;
}

export interface DeploymentUpdateCheckStatus {
  running: boolean;
}

export interface Secret {
  key: string | null;
  value: string | null;
  environmentVariable: string;
  deployments: string[];
  valueStatus?: 'STORED' | 'MISSING';
}

export interface SystemInformation {
  instanceName: string;
  gitUrl: string;
  version: string;
}

export interface UpgradeStatus {
  backupPresent: boolean;
  backupPath: string;
  secretVerificationRequired: boolean;
  secretVerificationAcknowledged: boolean;
  legacyEncryptionKeyConfigured: boolean;
}

export interface FederatedDeployment {
  name: string;
  state: string;
  message: string;
}

export interface FederatedInstance {
  id: string;
  instanceName: string;
  version: string;
  available: boolean;
  deployments: FederatedDeployment[];
  error: string;
}

export interface AuthenticatedUser {
  username: string;
  apiToken: boolean;
}

export interface AuthOptions {
  oidcEnabled: boolean;
  oidcLoginPath: string | null;
  localLoginEnabled: boolean;
}

export interface MachineToken {
  id: number;
  name: string;
  permissions: string[];
  createdBy: string;
  createdAt: string;
  expiresAt: string | null;
  revokedAt: string | null;
  lastUsedAt?: string | null;
}

export interface CreatedMachineToken {
  id: number;
  name: string;
  permissions: string[];
  createdAt: string;
  expiresAt: string | null;
  token: string;
}
