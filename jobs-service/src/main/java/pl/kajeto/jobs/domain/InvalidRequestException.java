package pl.kajeto.jobs.domain;

/** The request is well-formed JSON but asks for something the API does not offer (400). */
public class InvalidRequestException extends RuntimeException {

  public InvalidRequestException(String message) {
    super(message);
  }
}
