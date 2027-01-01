package com.quincaillerie.order.commande.domaine;

/**
 * Transition absente du cycle de vie (par exemple CONFIRMEE vers ANNULEE). C'est une erreur de
 * programmation ou un message incohérent : jamais un état à enregistrer.
 */
public class TransitionInterditeException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final StatutCommande depuis;
    private final StatutCommande vers;

    public TransitionInterditeException(StatutCommande depuis, StatutCommande vers) {
        super("Transition interdite : " + depuis + " vers " + vers);
        this.depuis = depuis;
        this.vers = vers;
    }

    public StatutCommande getDepuis() {
        return depuis;
    }

    public StatutCommande getVers() {
        return vers;
    }
}
