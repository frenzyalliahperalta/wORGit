package edu.bsu.worgit.service;

import java.time.Instant;

import edu.bsu.worgit.domain.AvatarRows;
import edu.bsu.worgit.domain.UserAccount;

/** avatar: gender, avatar and notice state (AvatarState.NONE for the System Administrator). */
public record LoginResult(String token, Instant expiresAt, UserAccount user, AvatarRows.AvatarState avatar) {}
