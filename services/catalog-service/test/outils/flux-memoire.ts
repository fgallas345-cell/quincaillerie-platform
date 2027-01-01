/**
 * Un flux de sortie en mémoire pour pino : chaque ligne de log écrite par l'application
 * est gardée, décodée en JSON, pour que les tests puissent la lire.
 */
export class FluxMemoire {
  readonly lignes: Record<string, unknown>[] = [];
  readonly brut: string[] = [];

  write(texte: string): void {
    for (const ligne of texte.split('\n').filter(Boolean)) {
      this.brut.push(ligne);
      this.lignes.push(JSON.parse(ligne) as Record<string, unknown>);
    }
  }

  /** Les lignes dont le message est exactement celui donné. */
  avecMessage(message: string): Record<string, unknown>[] {
    return this.lignes.filter((ligne) => ligne.message === message);
  }
}
