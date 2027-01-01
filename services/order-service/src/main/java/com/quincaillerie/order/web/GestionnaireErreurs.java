package com.quincaillerie.order.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.quincaillerie.order.commun.TypesProbleme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Point unique de traduction des erreurs en réponses Problem Details (RFC 9457).
 *
 * <p>{@link ResponseEntityExceptionHandler} gère déjà toutes les erreurs standard de
 * Spring MVC (corps illisible, méthode non autorisée, route inconnue...) et nos
 * {@code ErrorResponseException}. On complète trois choses :
 * <ul>
 *   <li>la liste des champs invalides, au lieu d'un vague « Invalid request content » ;</li>
 *   <li>le {@code correlationId} dans chaque réponse d'erreur, pour retrouver les logs ;</li>
 *   <li>une réponse 500 propre pour les erreurs imprévues, sans trace technique.</li>
 * </ul>
 */
@RestControllerAdvice
public class GestionnaireErreurs extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GestionnaireErreurs.class);

    /** Un champ refusé par la validation : ce que l'interface affiche à côté du champ. */
    public record ErreurChamp(String champ, String message) {
    }

    /** Corps JSON invalide (@Valid) quand seule la validation du corps s'applique. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var erreurs = new ArrayList<ErreurChamp>();
        ex.getBindingResult().getAllErrors().forEach(erreur -> erreurs.add(versErreurChamp(erreur)));
        return reponseDonneesInvalides(erreurs, ex, headers, request);
    }

    /**
     * En-têtes, paramètres et corps invalides quand la méthode du contrôleur porte des
     * contraintes sur ses paramètres (ici {@code Idempotency-Key}, {@code page}, {@code taille}).
     * Spring valide alors tous les paramètres d'un coup, corps compris.
     */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var erreurs = new ArrayList<ErreurChamp>();
        for (ParameterValidationResult resultat : ex.getParameterValidationResults()) {
            if (resultat instanceof ParameterErrors erreursCorps) {
                erreursCorps.getAllErrors().forEach(erreur -> erreurs.add(versErreurChamp(erreur)));
            } else {
                String nom = nomVisible(resultat);
                resultat.getResolvableErrors().forEach(erreur ->
                        erreurs.add(new ErreurChamp(nom, erreur.getDefaultMessage())));
            }
        }
        return reponseDonneesInvalides(erreurs, ex, headers, request);
    }

    /**
     * Corps illisible : JSON mal formé, valeur du mauvais type (texte au lieu d'un nombre), ou
     * octets qui ne sont pas de l'UTF-8 (curl ou PowerShell sous Windows sans charset=utf-8).
     * Sans ce message, l'appelant ne recevait que « Failed to read request ».
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Corps de la requête illisible : JSON mal formé, valeur du mauvais type, ou texte qui n'est pas "
                        + "encodé en UTF-8 (ajouter « charset=utf-8 » au Content-Type si besoin).");
        probleme.setType(TypesProbleme.DONNEES_INVALIDES);
        probleme.setTitle("Données invalides");
        return handleExceptionInternal(ex, probleme, headers, HttpStatus.BAD_REQUEST, request);
    }

    /** Toute erreur imprévue : 500, détail dans les logs, rien de technique dans la réponse. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> erreurImprevue(Exception ex, WebRequest request) {
        LOG.error("Erreur inattendue", ex);
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Une erreur inattendue s'est produite. Communiquez le correlationId au support.");
        probleme.setType(TypesProbleme.ERREUR_INTERNE);
        probleme.setTitle("Erreur interne");
        return createResponseEntity(probleme, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    /**
     * Dernière étape de TOUTES les réponses d'erreur de ce gestionnaire : c'est ici qu'on
     * ajoute le correlationId et l'adresse de la requête ({@code instance}).
     */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail probleme) {
            probleme.setProperty(FiltreCorrelationId.CLE_MDC, MDC.get(FiltreCorrelationId.CLE_MDC));
            if (probleme.getInstance() == null && request instanceof ServletWebRequest servlet) {
                probleme.setInstance(URI.create(servlet.getRequest().getRequestURI()));
            }
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private ResponseEntity<Object> reponseDonneesInvalides(List<ErreurChamp> erreurs, Exception ex,
            HttpHeaders headers, WebRequest request) {
        erreurs.sort(Comparator.comparing(ErreurChamp::champ).thenComparing(ErreurChamp::message));
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "La requête contient des données invalides.");
        probleme.setType(TypesProbleme.DONNEES_INVALIDES);
        probleme.setTitle("Données invalides");
        probleme.setProperty("erreurs", erreurs);
        return handleExceptionInternal(ex, probleme, headers, HttpStatus.BAD_REQUEST, request);
    }

    private static ErreurChamp versErreurChamp(ObjectError erreur) {
        String champ = erreur instanceof FieldError champErreur ? champErreur.getField() : erreur.getObjectName();
        return new ErreurChamp(champ, erreur.getDefaultMessage());
    }

    /** Le nom que le client connaît : celui de l'en-tête ou du paramètre d'URL, pas celui de Java. */
    private static String nomVisible(ParameterValidationResult resultat) {
        var parametre = resultat.getMethodParameter();
        RequestHeader enTete = parametre.getParameterAnnotation(RequestHeader.class);
        if (enTete != null && !enTete.value().isEmpty()) {
            return enTete.value();
        }
        RequestParam param = parametre.getParameterAnnotation(RequestParam.class);
        if (param != null && !param.value().isEmpty()) {
            return param.value();
        }
        return parametre.getParameterName();
    }
}
