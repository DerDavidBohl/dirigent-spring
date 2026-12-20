export class RequestGeneration {
  private generation = 0;

  invalidate(): void {
    this.generation++;
  }

  begin(): number {
    return ++this.generation;
  }

  current(): number {
    return this.generation;
  }

  isCurrent(generation: number): boolean {
    return generation === this.generation;
  }
}
