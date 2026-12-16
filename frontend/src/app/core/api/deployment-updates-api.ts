import {Injectable, inject} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';
import {DeploymentUpdate, DeploymentUpdateCheckStatus} from './models';
import {FederationTarget} from '../federation/federation-target';

@Injectable({providedIn: 'root'})
export class DeploymentUpdatesApi {
  private readonly http = inject(HttpClient);
  private readonly target = inject(FederationTarget);

  list(): Observable<DeploymentUpdate[]> {
    return this.http.get<DeploymentUpdate[]>(this.target.apiPath('/deployment-updates'));
  }

  check(): Observable<DeploymentUpdateCheckStatus> {
    return this.http.post<DeploymentUpdateCheckStatus>(this.target.apiPath('/deployment-updates/check'), {});
  }

  checkStatus(): Observable<DeploymentUpdateCheckStatus> {
    return this.http.get<DeploymentUpdateCheckStatus>(this.target.apiPath('/deployment-updates/check/status'));
  }

  apply(update: DeploymentUpdate): Observable<void> {
    return this.http.post<void>(this.target.apiPath('/deployment-updates/run'), update);
  }
}