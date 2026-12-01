package dev.pacto.challenge.controller;

import dev.pacto.challenge.ChallengeNotFoundException;
import dev.pacto.challenge.ChallengeQueryService;
import dev.pacto.challenge.InvalidChallengeActorException;
import dev.pacto.challenge.dto.ChallengeViewResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/challenges")
public class ChallengeQueryController {

    private final ChallengeQueryService challengeQueryService;

    public ChallengeQueryController(
            ChallengeQueryService challengeQueryService) {

        this.challengeQueryService = challengeQueryService;
    }

    @GetMapping
    public List<ChallengeViewResponse> getChallenges(
            @RequestHeader("X-Actor-Id") UUID actorId) {

        return challengeQueryService.getChallenges(actorId);
    }

    @GetMapping("/{challengeId}")
    public ChallengeViewResponse getChallenge(
            @PathVariable("challengeId") UUID challengeId,
            @RequestHeader("X-Actor-Id") UUID actorId) {

        return challengeQueryService.getChallenge(
                challengeId,
                actorId);
    }

    @ExceptionHandler(ChallengeNotFoundException.class)
    public ProblemDetail handleNotFound(
            ChallengeNotFoundException exception) {

        return ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                exception.getMessage());
    }

    @ExceptionHandler(InvalidChallengeActorException.class)
    public ProblemDetail handleInvalidActor(
            InvalidChallengeActorException exception) {

        return ProblemDetail.forStatusAndDetail(
                HttpStatus.FORBIDDEN,
                exception.getMessage());
    }
}