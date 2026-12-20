import {ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal} from '@angular/core';
import {takeUntilDestroyed} from '@angular/core/rxjs-interop';
import {Observable, filter, interval, startWith, switchMap, take, timeout} from 'rxjs';
import {DeploymentUpdatesApi} from '../../core/api/deployment-updates-api';
import {DeploymentUpdate} from '../../core/api/models';
import {FederationDirectory} from '../../core/federation/federation-directory';
import {FederationTarget} from '../../core/federation/federation-target';
import {polledResource} from '../../core/polled-resource';
import {RequestGeneration} from '../../core/request-generation';
import {StatusLine} from '../../ui/status-line';

@Component({
  selector: 'app-updates',
  imports: [StatusLine],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="text-2xl font-semibold">Image updates</h1>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-300" data-testid="updates-instance">
      Instance: {{ selectedName() }}
    </p>

    <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
      <h2 class="text-lg font-semibold">Available updates</h2>
      <button type="button" class="rounded-md bg-brand-600 px-3 py-2 text-sm font-medium text-white hover:bg-brand-700 disabled:opacity-60"
              data-testid="check-updates" [disabled]="busy() !== '' || scanStatus.data()?.running === true" (click)="check()">
        {{ busy() === 'check' ? 'Checking…' : 'Check for updates' }}
      </button>
    </div>

    <app-status-line [loading]="updates.loading()" [error]="updates.error()" [lastUpdated]="updates.lastUpdated()" />
    @if (error()) {
      <p role="alert" class="mt-3 rounded-md bg-alert-50 px-3 py-2 text-sm text-alert-700 dark:bg-alert-900 dark:text-alert-300">{{ error() }}</p>
    }
    @if (updates.loading() && !updates.data()) {
      <p role="status" class="mt-3 text-sm">Loading image updates…</p>
    } @else if (updates.data()?.length === 0) {
      <p class="mt-3 text-sm text-slate-600 dark:text-slate-300" data-testid="no-updates">No image updates found.</p>
    } @else if (updates.data(); as items) {
      <div class="mt-3 overflow-x-auto rounded-lg bg-white ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-700">
        <table class="w-full text-left text-sm">
          <caption class="sr-only">Discovered image updates</caption>
          <thead>
            <tr class="border-b border-slate-200 dark:border-slate-700">
              <th scope="col" class="px-3 py-2 font-semibold">Deployment</th>
              <th scope="col" class="px-3 py-2 font-semibold">Service</th>
              <th scope="col" class="px-3 py-2 font-semibold">Image</th>
              <th scope="col" class="px-3 py-2 font-semibold">Status</th>
              <th scope="col" class="px-3 py-2 font-semibold">Outcome</th>
              <th scope="col" class="px-3 py-2"><span class="sr-only">Actions</span></th>
            </tr>
          </thead>
          <tbody>
            @for (update of items; track updateKey(update)) {
              <tr class="border-b border-slate-100 align-top last:border-0 dark:border-slate-800" data-testid="update-row">
                <td class="px-3 py-2 font-medium">{{ update.deploymentName }}</td>
                <td class="px-3 py-2">{{ update.service }}</td>
                <td class="max-w-xs wrap-break-word px-3 py-2">
                  <code>{{ update.image }}</code>
                  <div class="mt-1 text-xs">Digest: <code>{{ update.digest || 'Unavailable' }}</code></div>
                  @if (update.version) { <div class="mt-1 text-xs">Version: {{ update.version }}</div> }
                </td>
                <td class="px-3 py-2" data-testid="update-status">{{ statusLabel(update) }}</td>
                <td class="max-w-sm whitespace-pre-wrap wrap-break-word px-3 py-2">{{ update.message || 'A newer image is available' }}</td>
                <td class="px-3 py-2">
                  <button type="button" class="rounded-md px-3 py-1.5 text-sm font-medium ring-1 ring-slate-300 hover:bg-slate-100 disabled:opacity-50 dark:ring-slate-600 dark:hover:bg-slate-800"
                      data-testid="apply-update" [disabled]="(update.isRunning && update.status !== 'PULLING') || busy() !== ''" (click)="apply(update)">
                    {{ busy() === updateKey(update) ? 'Applying…' : 'Update' }}
                  </button>
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    }
  `
})
export class Updates {
  private readonly api = inject(DeploymentUpdatesApi);
  private readonly directory = inject(FederationDirectory);
  private readonly target = inject(FederationTarget);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly selectedName = computed(() => {
    const id = this.target.selectedId();
    return this.directory.instances().find(instance => instance.id === id)?.instanceName ?? id;
  });
  protected readonly updates = polledResource(() => this.api.list(), 2000, this.target.selectionChanges);
  protected readonly scanStatus = polledResource(() => this.api.checkStatus(), 500, this.target.selectionChanges);
  protected readonly error = signal('');
  protected readonly busy = signal('');
  private selectionGeneration = new RequestGeneration();

  constructor() {
    this.target.selectionChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.selectionGeneration.invalidate();
      this.error.set('');
      this.busy.set('');
    });
  }

  protected check(): void {
    if (this.busy() !== '' || this.scanStatus.data()?.running) {
      return;
    }
    const generation = this.selectionGeneration.current();
    this.busy.set('check');
    this.error.set('');
    this.api.check().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: status => {
        if (!this.selectionGeneration.isCurrent(generation)) {
          return;
        }
        if (!status.running) {
          this.finishCheck();
          return;
        }
        interval(500).pipe(
          startWith(0),
          switchMap(() => this.api.checkStatus()),
          filter(currentStatus => !currentStatus.running),
          take(1),
          timeout({first: 120_000}),
          takeUntilDestroyed(this.destroyRef)
        ).subscribe({
          next: () => {
            if (this.selectionGeneration.isCurrent(generation)) {
              this.finishCheck();
            }
          },
          error: () => {
            if (this.selectionGeneration.isCurrent(generation)) {
              this.busy.set('');
              this.error.set('Could not confirm that the image update scan completed.');
              this.scanStatus.refresh();
            }
          }
        });
      },
      error: () => {
        if (!this.selectionGeneration.isCurrent(generation)) {
          return;
        }
        this.busy.set('');
        this.error.set('Could not check for image updates.');
      }
    });
  }

  protected apply(update: DeploymentUpdate): void {
    if (update.isRunning && update.status !== 'PULLING') {
      return;
    }
    this.runAction(this.updateKey(update), () => this.api.apply(update));
  }

  protected updateKey(update: DeploymentUpdate): string {
    return `${update.deploymentName}/${update.service}/${update.image}`;
  }

  protected statusLabel(update: DeploymentUpdate): string {
    if (update.status === 'DISCOVERED') {
      return 'Available';
    }
    return update.status.toLowerCase().split('_').map(part => part[0].toUpperCase() + part.slice(1)).join(' ');
  }

  private runAction(action: string, request: () => Observable<void>): void {
    if (this.busy()) {
      return;
    }
    const generation = this.selectionGeneration.current();
    this.busy.set(action);
    this.error.set('');
    request().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        if (!this.selectionGeneration.isCurrent(generation)) {
          return;
        }
        this.busy.set('');
        this.updates.refresh();
      },
      error: () => {
        if (!this.selectionGeneration.isCurrent(generation)) {
          return;
        }
        this.busy.set('');
        this.error.set(action === 'check' ? 'Could not check for image updates.' : 'Could not apply the image update.');
      }
    });
  }

  private finishCheck(): void {
    this.busy.set('');
    this.scanStatus.refresh();
    this.updates.refresh();
  }
}