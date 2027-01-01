package com.quincaillerie.order.commun;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.UUID;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * Un identifiant doit être un UUID conforme à la RFC 9562 : version de 1 à 8 (13e chiffre)
 * et variante RFC (17e chiffre : 8, 9, a ou b).
 *
 * <p>Pourquoi : Java accepte n'importe quel texte au format 8-4-4-4-12
 * ({@code 00000000-0000-0000-0000-000000000001}), mais catalog-service exige un UUID
 * conforme. Sans ce contrôle, order-service transmettait l'identifiant, recevait un 400 du
 * catalogue, et répondait 500 au client pour une simple donnée invalide (trouvé pendant la
 * recette R-08). Les deux services appliquent maintenant la même règle, à l'entrée.
 */
@Documented
@Constraint(validatedBy = IdentifiantConforme.Verificateur.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface IdentifiantConforme {

    String message() default "doit être un UUID conforme à la RFC 9562 (version 1 à 8)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** La vérification elle-même ; null est laissé à @NotNull. */
    class Verificateur implements ConstraintValidator<IdentifiantConforme, UUID> {

        /** Variante RFC (bits « 10 ») : valeur 2 pour {@link UUID#variant()}. */
        private static final int VARIANTE_RFC = 2;

        @Override
        public boolean isValid(UUID identifiant, ConstraintValidatorContext contexte) {
            return identifiant == null
                    || (identifiant.variant() == VARIANTE_RFC
                        && identifiant.version() >= 1 && identifiant.version() <= 8);
        }
    }
}
