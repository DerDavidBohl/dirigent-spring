import {Injectable, inject} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';
import {CreatedMachineToken, MachineToken} from './models';
import {FederationTarget} from '../federation/federation-target';

@Injectable({providedIn: 'root'})
export class TokensApi {
  private readonly http = inject(HttpClient);
  private readonly target = inject(FederationTarget);

  list(): Observable<MachineToken[]> {
    return this.http.get<MachineToken[]>(this.target.apiPath('/auth/tokens'));
  }

  create(name: string, permissions: string[], expiresAt: string | null): Observable<CreatedMachineToken> {
    return this.http.post<CreatedMachineToken>(this.target.apiPath('/auth/tokens'), {name, permissions, expiresAt});
  }

  revoke(id: number): Observable<void> {
    return this.http.delete<void>(this.target.apiPath(`/auth/tokens/${id}`));
  }
}
