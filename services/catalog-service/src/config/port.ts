/**
 * Ports de la plateforme : gateway 8080, order 8081, catalog 8082, inventory 8083,
 * payment 8084.
 */
export const PORT_PAR_DEFAUT = 8082;

/**
 * Lit le port d'écoute dans l'environnement.
 *
 * @throws Error si PORT est présent mais n'est pas un numéro de port valide
 */
export function lirePort(env: NodeJS.ProcessEnv): number {
  const valeur = env.PORT;
  if (valeur === undefined || valeur === '') {
    return PORT_PAR_DEFAUT;
  }
  // Number('8082abc') donne NaN ; parseInt l'accepterait en silence et lirait 8082.
  const port = Number(valeur);
  if (!Number.isInteger(port) || port < 1 || port > 65_535) {
    throw new Error(
      `PORT invalide : « ${valeur} » (entier de 1 à 65535 attendu)`,
    );
  }
  return port;
}
