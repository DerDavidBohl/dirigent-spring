import {Injectable, inject} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';
import {SystemInformation, UpgradeStatus} from './models';
import {FederationTarget} from '../federation/federation-target';

@Injectable({providedIn: 'root'})
export class SystemApi {
  private readonly http = inject(HttpClient);
  private readonly target = inject(FederationTarget);

  info(): Observable<SystemInformation> {
    return this.http.get<SystemInformation>(this.target.apiPath('/system-information'));
  }

  upgradeStatus(): Observable<UpgradeStatus> {
    return this.http.get<UpgradeStatus>(this.target.apiPath('/system-information/upgrade-status'));
  }

  acknowledgeSecretVerification(): Observable<void> {
    return this.http.post<void>(this.target.apiPath('/system-information/upgrade-status/acknowledge-secret-verification'), {});
  }
}
