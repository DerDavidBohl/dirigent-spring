import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {Observable, of, throwError} from 'rxjs';
import {DeploymentsApi} from '../../core/api/deployments-api';
import {DeploymentUpdatesApi} from '../../core/api/deployment-updates-api';
import {SystemApi} from '../../core/api/system-api';
import {DeploymentState, DeploymentUpdate} from '../../core/api/models';
import {Dashboard} from './dashboard';

describe('Dashboard', () => {
  const list = vi.fn<() => Observable<DeploymentState[]>>();
  const updatesList = vi.fn<() => Observable<DeploymentUpdate[]>>();
  function render(deployments: DeploymentState[], legacyEncryptionKeyConfigured = false, updates: DeploymentUpdate[] = []) {
    list.mockReturnValue(of(deployments));
    updatesList.mockReturnValue(of(updates));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {provide: DeploymentsApi, useValue: {list, start: vi.fn(), stop: vi.fn()}},
        {provide: DeploymentUpdatesApi, useValue: {list: updatesList}},
        {provide: SystemApi, useValue: {
          info: () => of({instanceName: 'home-lab', gitUrl: 'https://git.example/repo.git', version: '4.0.0-SNAPSHOT'}),
          upgradeStatus: () => of({backupPresent: false, backupPath: '', secretVerificationRequired: false,
            secretVerificationAcknowledged: false, legacyEncryptionKeyConfigured}),
          acknowledgeSecretVerification: () => of(undefined)
        }}
      ]
    });
    const fixture = TestBed.createComponent(Dashboard);
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return {fixture, el: fixture.nativeElement as HTMLElement};
  }

  const dep = (name: string, state: string, message: string | null = null): DeploymentState => ({name, state, message, source: 'src'});

  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => vi.useRealTimers());

  it('shows nonzero deployment counts and links tiles to the filtered deployments page', () => {
    const {el} = render([dep('a', 'RUNNING'), dep('b', 'RUNNING'), dep('c', 'FAILED', 'boom')]);
    const tiles = Array.from(el.querySelectorAll('[data-testid=state-tile]'));
    expect(tiles.length).toBe(2);
    const running = tiles.find(t => t.textContent?.includes('RUNNING'))!;
    expect(running.querySelector('[data-testid=tile-count]')?.textContent?.trim()).toBe('2');
    expect(running.getAttribute('href')).toBe('/deployments?state=RUNNING');
    expect(tiles.find(t => t.textContent?.includes('FAILED'))?.getAttribute('href')).toBe('/deployments?state=FAILED');
    expect(tiles.some(t => t.textContent?.includes('STOPPED'))).toBe(false);
  });

  it('lists failed deployments with their message', () => {
    const {el} = render([dep('a', 'RUNNING'), dep('c', 'FAILED', 'compose exited 1')]);
    const items = el.querySelectorAll('[data-testid=failed-item]');
    expect(items.length).toBe(1);
    expect(items[0].textContent).toContain('compose exited 1');
  });

  it('says so when nothing needs attention', () => {
    const {el} = render([dep('a', 'RUNNING')]);
    expect(el.querySelector('[data-testid=no-failures]')).not.toBeNull();
  });

  it('shows system information including the running backend version', () => {
    const {el} = render([]);
    expect(el.querySelector('[data-testid=instance-name]')?.textContent).toBe('home-lab');
    expect(el.querySelector('[data-testid=instance-version]')?.textContent).toBe('4.0.0-SNAPSHOT');
    expect(el.querySelector('[data-testid=git-url]')?.textContent).toContain('git.example');
    const gitLink = el.querySelector('[data-testid=git-url] a');
    expect(gitLink?.getAttribute('href')).toBe('https://git.example/repo.git');
    expect(gitLink?.getAttribute('target')).toBe('_blank');
    expect(gitLink?.getAttribute('rel')).toBe('noopener noreferrer');
  });

  it('offers no lifecycle actions', () => {
    const {el} = render([dep('a', 'RUNNING')]);
    const labels = Array.from(el.querySelectorAll('button')).map(b => b.textContent?.trim());
    expect(labels).toEqual([]);
  });

  it('shows pending updates and links to the selected instance Updates page', () => {
    const pending: DeploymentUpdate = {
      deploymentName: 'api', service: 'web', image: 'example.test/app:latest',
      isRunning: false, status: 'DISCOVERED', message: 'A newer image is available'
    };
    const completed: DeploymentUpdate = {...pending, service: 'worker', status: 'SUCCEEDED'};
    const {el} = render([], false, [pending, completed]);
    expect(el.querySelectorAll('[data-testid=pending-update]').length).toBe(1);
    expect(el.querySelector('[data-testid=pending-update]')?.textContent).toContain('example.test/app:latest');
    expect(Array.from(el.querySelectorAll('a')).find(link => link.textContent?.includes('View updates'))?.getAttribute('href'))
      .toBe('/updates');
  });

  it('shows an error state when deployments cannot be loaded', () => {
    list.mockReturnValue(throwError(() => new Error('down')));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {provide: DeploymentsApi, useValue: {list}},
        {provide: DeploymentUpdatesApi, useValue: {list: () => of([])}},
        {provide: SystemApi, useValue: {info: () => of({instanceName: 'x', gitUrl: 'y', version: '4.0.0-SNAPSHOT'})}}
      ]
    });
    const fixture = TestBed.createComponent(Dashboard);
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Could not refresh');
  });

  it('shows an unavailable version when system information cannot be loaded', () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {provide: DeploymentsApi, useValue: {list: () => of([])}},
        {provide: DeploymentUpdatesApi, useValue: {list: () => of([])}},
        {provide: SystemApi, useValue: {info: () => throwError(() => new Error('offline'))}}
      ]
    });
    const fixture = TestBed.createComponent(Dashboard);
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid=instance-version]')?.textContent?.trim())
      .toBe('Unavailable');
  });

  it('shows a legacy secret-key compatibility warning without displaying the key', () => {
    const {el} = render([dep('a', 'RUNNING')], true);
    const warning = el.querySelector('[data-testid=legacy-key-warning]');
    expect(warning).not.toBeNull();
    expect(warning?.textContent).toContain('Legacy secret-key compatibility is active');
    expect(warning?.textContent).not.toContain('0123456789abcdef');
  });

  it('does not show the legacy warning after old-key compatibility is absent', () => {
    const {el} = render([dep('a', 'RUNNING')], false);
    expect(el.querySelector('[data-testid=legacy-key-warning]')).toBeNull();
  });
});
