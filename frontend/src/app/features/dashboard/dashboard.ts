import {ChangeDetectionStrategy, Component, computed, inject} from '@angular/core';
import {RouterLink} from '@angular/router';
import {DeploymentsApi} from '../../core/api/deployments-api';
import {DeploymentUpdatesApi} from '../../core/api/deployment-updates-api';
import {SystemApi} from '../../core/api/system-api';
import {polledResource} from '../../core/polled-resource';
import {DEPLOYMENT_STATES} from '../../core/state-tone';
import {StateBadge} from '../../ui/state-badge';
import {StatusLine} from '../../ui/status-line';
import {FederationTarget} from '../../core/federation/federation-target';

// UX-007: read-only overview; lifecycle actions live on the deployments page.
@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, StateBadge, StatusLine],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="text-2xl font-semibold">Dashboard</h1>

    <section aria-labelledby="states-heading" class="mt-6">
      <h2 id="states-heading" class="text-lg font-semibold">Deployments by state</h2>
      <app-status-line [loading]="deployments.loading()" [error]="deployments.error()" [lastUpdated]="deployments.lastUpdated()" />
      <ul class="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-4">
        @for (tile of tiles(); track tile.state) {
          <li>
            <a routerLink="/deployments" [queryParams]="{state: tile.state}" queryParamsHandling="merge" data-testid="state-tile"
               class="block rounded-lg bg-white p-4 ring-1 ring-slate-200 hover:ring-brand-400 dark:bg-slate-900 dark:ring-slate-700 dark:hover:ring-accent-400">
              <span class="block text-3xl font-semibold" data-testid="tile-count">{{ tile.count }}</span>
              <app-state-badge [state]="tile.state" />
            </a>
          </li>
        }
      </ul>
    </section>

    <div class="mt-8 grid gap-6 lg:grid-cols-2">
      <section aria-labelledby="attention-heading" class="rounded-lg bg-white p-4 ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-700">
        <h2 id="attention-heading" class="text-lg font-semibold">Needs attention</h2>
        @if (failed().length === 0) {
          <p class="mt-2 text-sm text-slate-600 dark:text-slate-300" data-testid="no-failures">No failed deployments.</p>
        } @else {
          <ul class="mt-2 divide-y divide-slate-200 dark:divide-slate-700">
            @for (item of failed(); track item.name) {
              <li class="py-2" data-testid="failed-item">
                <p class="flex items-center gap-2 font-medium">{{ item.name }} <app-state-badge [state]="item.state" /></p>
                <p class="mt-1 whitespace-pre-wrap wrap-break-word text-sm text-slate-600 dark:text-slate-300">{{ item.message }}</p>
              </li>
            }
          </ul>
        }
      </section>

      <section aria-labelledby="updates-heading" class="rounded-lg bg-white p-4 ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-700">
        <div class="flex items-center justify-between gap-3">
          <h2 id="updates-heading" class="text-lg font-semibold">Pending image updates</h2>
          <a routerLink="/updates" queryParamsHandling="merge" class="text-sm font-medium text-brand-700 underline dark:text-accent-300">View updates</a>
        </div>
        <app-status-line [loading]="updates.loading()" [error]="updates.error()" [lastUpdated]="updates.lastUpdated()" />
        @if (pendingUpdates().length === 0) {
          <p class="mt-2 text-sm text-slate-600 dark:text-slate-300" data-testid="no-pending-updates">No pending image updates.</p>
        } @else {
          <ul class="mt-2 divide-y divide-slate-200 dark:divide-slate-700">
            @for (update of pendingUpdates(); track update.deploymentName + '/' + update.service + '/' + update.image) {
              <li class="py-2" data-testid="pending-update">
                <p class="font-medium">{{ update.deploymentName }} / {{ update.service }}</p>
                <code class="mt-1 block wrap-break-word text-sm text-slate-600 dark:text-slate-300">{{ update.image }}</code>
              </li>
            }
          </ul>
        }
      </section>

    </div>

    <section aria-labelledby="system-heading" class="mt-6 rounded-lg bg-white p-4 ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-700">
      <h2 id="system-heading" class="text-lg font-semibold">System</h2>
      <dl class="mt-2 grid gap-1 text-sm sm:grid-cols-[max-content_1fr] sm:gap-x-4">
        <dt class="font-medium">Version</dt>
        <dd data-testid="instance-version">{{ system.error() ? 'Unavailable' : (system.data()?.version || 'Unknown') }}</dd>
        @if (system.data(); as info) {
          <dt class="font-medium">Instance</dt>
          <dd data-testid="instance-name">{{ info.instanceName }}</dd>
          <dt class="font-medium">Git source</dt>
          <dd class="wrap-break-word" data-testid="git-url"><a href="{{ info.gitUrl }}" target="_blank" rel="noopener noreferrer">{{ info.gitUrl }}</a></dd>
        }
      </dl>
      @if (upgradeStatus.data(); as upgrade) {
        @if (upgrade.legacyEncryptionKeyConfigured) {
          <div class="mt-3 rounded-md border border-amber-300 p-3 text-sm text-amber-900 dark:border-amber-700 dark:text-amber-200" data-testid="legacy-key-warning">
            <p class="font-medium">Legacy secret-key compatibility is active</p>
            <p class="mt-1"><code>DIRIGENT_SECRETS_ENCRYPTION_KEY</code> is accepted only for 3.x-to-4.0 migration compatibility. Normal 4.0 secret storage uses the separate storage key. Retain or remove the legacy setting only after migration and rollback needs are resolved.</p>
          </div>
        }
        @if (upgrade.backupPresent) {
          <div class="mt-3 rounded-md border border-amber-300 p-3 text-sm text-amber-900 dark:border-amber-700 dark:text-amber-200" data-testid="upgrade-backup-hint">
            <p class="font-medium">Pre-upgrade database backup retained</p>
            <p class="mt-1">Locate and remove it only after rollback is no longer needed. Backup: <code>{{ upgrade.backupPath }}</code>. Retain the matching 3.x key for rollback; backups are sensitive.</p>
          </div>
        }
        @if (upgrade.secretVerificationRequired) {
          <div class="mt-3 rounded-md border border-amber-300 p-3 text-sm text-amber-900 dark:border-amber-700 dark:text-amber-200" data-testid="upgrade-secret-hint">
            <p class="font-medium">Verify migrated secret values</p>
            <p class="mt-1">Check affected services and replace incorrect values. Acknowledging this reminder does not prove correctness.</p>
            <button type="button" class="mt-2 rounded-md border px-3 py-1 text-sm" (click)="acknowledgeUpgradeHint()">Acknowledge verification reminder</button>
          </div>
        }
      }
      <app-status-line
        [loading]="system.loading()"
        [error]="system.error()"
        [lastUpdated]="system.lastUpdated()"
        class="mt-4"
      />
    </section>
  `,
})
export class Dashboard {
  private readonly deploymentsApi = inject(DeploymentsApi);
  private readonly deploymentUpdatesApi = inject(DeploymentUpdatesApi);
  private readonly systemApi = inject(SystemApi);
  private readonly target = inject(FederationTarget);

  protected readonly deployments = polledResource(() => this.deploymentsApi.list(), 2000, this.target.selectionChanges);
  protected readonly updates = polledResource(() => this.deploymentUpdatesApi.list(), 2000, this.target.selectionChanges);
  protected readonly system = polledResource(() => this.systemApi.info(), 60_000, this.target.selectionChanges);
  protected readonly upgradeStatus = polledResource(() => this.systemApi.upgradeStatus(), 60_000, this.target.selectionChanges);

  protected readonly tiles = computed(() => {
    const list = this.deployments.data() ?? [];
    return DEPLOYMENT_STATES.map(state => ({state, count: list.filter(d => d.state === state).length})).filter(item => item.count > 0);
  });
  protected readonly failed = computed(() => (this.deployments.data() ?? []).filter(d => d.state === 'FAILED'));
  protected readonly pendingUpdates = computed(() => (this.updates.data() ?? [])
    .filter(update => update.status === 'DISCOVERED' || update.status === 'RUNNING'));

  acknowledgeUpgradeHint() {
    this.systemApi.acknowledgeSecretVerification().subscribe(() => this.upgradeStatus.refresh());
  }
}
