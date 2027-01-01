/**
 * Ports de la plateforme : gateway 8080, order 8081, catalog 8082, inventory 8083,
 * payment 8084.
 */
export const PORT_PAR_DEFAUT = 8084;

/**
 * Lit un numéro de port dans l'environnement.
 *
 * @throws Error si la variable est présente mais n'est pas un numéro de port valide
 */
export function lirePortVariable(
  env: NodeJS.ProcessEnv,
  nom: string,
  defaut: number,
): number {
  const valeur = env[nom];
  if (valeur === undefined || valeur === '') {
    return defaut;
  }
  // Number('8082abc') donne NaN ; parseInt l'accepterait en silence et lirait 8082.
  const port = Number(valeur);
  if (!Number.isInteger(port) || port < 1 || port > 65_535) {
    throw new Error(
      `${nom} invalide : « ${valeur} » (entier de 1 à 65535 attendu)`,
    );
  }
  return port;
}

/** Port d'écoute HTTP du service (variable PORT, 8084 par défaut). */
export function lirePort(env: NodeJS.ProcessEnv): number {
  return lirePortVariable(env, 'PORT', PORT_PAR_DEFAUT);
}
