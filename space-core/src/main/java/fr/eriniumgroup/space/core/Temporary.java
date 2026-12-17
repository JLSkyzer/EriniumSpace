package fr.eriniumgroup.space.core;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Code provisoire : il tient la place d'une capacité qui n'existe pas encore, le plus souvent dans AxionEngine. Il
 * reste derrière la signature définitive de l'API, pour que le retirer ne casse aucun mod.
 *
 * <p>{@code gradlew listTemporary} en donne la liste. Toute publication est refusée tant qu'il en reste.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.CONSTRUCTOR, ElementType.FIELD, ElementType.PACKAGE,
        ElementType.LOCAL_VARIABLE})
public @interface Temporary {

    /** {@return ce qui permettra de retirer ce code : un jalon ou une demande, comme {@code "AxionEngine M14"}} */
    String until();

    /** {@return ce qui est provisoire, et pourquoi} */
    String reason();
}
