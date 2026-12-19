import {TestBed} from '@angular/core/testing';
import {signal} from '@angular/core';
import {Observable, of, throwError} from 'rxjs';
import {DeploymentUpdatesApi} from '../../core/api/deployment-updates-api';
import {DeploymentUpdate, DeploymentUpdateCheckStatus} from '../../core/api/models';
import {FederationDirectory} from '../../core/federation/federation-directory';
import {FederationTarget} from '../../core/federation/federation-target';
import {Updates} from './updates';

describe('Updates', () => {
  const list = vi.fn<() => Observable<DeploymentUpdate[]>>();
  const check = vi.fn<() => Observable<DeploymentUpdateCheckStatus>>();
  const checkStatus = vi.fn<() => Observable<DeploymentUpdateCheckStatus>>();
  const apply = vi.fn<(update: DeploymentUpdate) => Observable<void>>();

  const update: DeploymentUpdate = {
    deploymentName: 'api', service: 'web', image: 'example.test/app:latest',
    isRunning: false, status: 'DISCOVERED', message: 'A newer image is available'
  };

  function render(rows: DeploymentUpdate[] = [update]) {
    list.mockReturnValue(of(rows));
    check.mockReturnValue(of({running: false}));
    checkStatus.mockReturnValue(of({running: false}));
    apply.mockReturnValue(of(undefined));
    TestBed.configureTestingModule({providers: [
      {provide: DeploymentUpdatesApi, useValue: {list, check, checkStatus, apply}},
      {provide: FederationDirectory, useValue: {instances: signal([
        {id: 'office', instanceName: 'Office', available: true, deployments: [], error: ''}
      ])}}
    ]});
    const fixture = TestBed.createComponent(Updates);
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return {fixture, el: fixture.nativeElement as HTMLElement};
  }

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('shows discovered update details and available action', () => {
    const {el} = render();
    expect(el.querySelectorAll('[data-testid=update-row]').length).toBe(1);
    expect(el.textContent).toContain('example.test/app:latest');
    expect(el.querySelector('[data-testid=update-status]')?.textContent).toBe('Available');
    expect((el.querySelector('[data-testid=apply-update]') as HTMLButtonElement).disabled).toBe(false);
  });

  it('shows new image metadata and accepts an update during downloading', () => {
    const pulling = {...update, status: 'PULLING' as const, isRunning: true,
      digest: 'sha256:abcdef', version: '2.4.0'};
    const {fixture, el} = render([pulling]);
    expect(el.textContent).toContain('sha256:abcdef');
    expect(el.textContent).toContain('2.4.0');
    const button = el.querySelector('[data-testid=apply-update]') as HTMLButtonElement;
    expect(button.disabled).toBe(false);
    button.click();
    fixture.detectChanges();
    expect(apply).toHaveBeenCalledWith(pulling);
  });

  it('distinguishes automatic pull states from applying an update', () => {
    const pullingUpdates: DeploymentUpdate[] = [
      {...update, status: 'PULLING', isRunning: true, message: 'Downloading image'},
      {...update, service: 'worker', status: 'PULLED', message: 'Image downloaded; apply when ready'},
      {...update, service: 'failed', status: 'PULL_FAILED', message: 'Image pull failed; it will be retried'}
    ];
    const {el} = render(pullingUpdates);
    const rows = Array.from(el.querySelectorAll('[data-testid=update-row]'));
    expect(rows.map(row => row.querySelector('[data-testid=update-status]')?.textContent?.trim()))
      .toEqual(['Pulling', 'Pulled', 'Pull Failed']);
  });

  it('checks for updates and refreshes the list after acknowledgment', () => {
    const {fixture, el} = render();
    (el.querySelector('[data-testid=check-updates]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(check).toHaveBeenCalledOnce();
    expect(list).toHaveBeenCalledTimes(2);
  });

  it('keeps the check button disabled until the active scan completes', () => {
    const {fixture, el} = render();
    check.mockReturnValue(of({running: true}));
    checkStatus.mockReturnValueOnce(of({running: true})).mockReturnValueOnce(of({running: false}));
    const button = el.querySelector('[data-testid=check-updates]') as HTMLButtonElement;

    button.click();
    fixture.detectChanges();
    expect(button.disabled).toBe(true);

    vi.advanceTimersByTime(500);
    fixture.detectChanges();
    expect(button.disabled).toBe(false);
  });

  it('removes a successfully applied update from the list', () => {
    const {fixture, el} = render();
    apply.mockImplementation(() => {
      list.mockReturnValue(of([]));
      return of(undefined);
    });
    (el.querySelector('[data-testid=apply-update]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(apply).toHaveBeenCalledWith(update);
    expect(list).toHaveBeenCalledTimes(2);
    expect(el.querySelector('[data-testid=update-row]')).toBeNull();
    expect(el.querySelector('[data-testid=no-updates]')).not.toBeNull();
  });

  it('shows the empty state', () => {
    const empty = render([]);
    expect(empty.el.querySelector('[data-testid=no-updates]')?.textContent).toContain('No image updates');
  });

  it('shows an actionable scan error', () => {
    const failed = render();
    check.mockReturnValue(throwError(() => new Error('offline')));
    (failed.el.querySelector('[data-testid=check-updates]') as HTMLButtonElement).click();
    failed.fixture.detectChanges();
    expect(failed.el.querySelector('[role=alert]')?.textContent).toContain('Could not check');
  });

  it('reloads and identifies the selected remote instance', () => {
    const {fixture, el} = render();
    TestBed.inject(FederationTarget).select('office');
    fixture.detectChanges();
    expect(el.querySelector('[data-testid=updates-instance]')?.textContent).toContain('Office');
    expect(list).toHaveBeenCalledTimes(2);
  });
});