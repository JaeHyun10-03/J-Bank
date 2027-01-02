package com.jbank.batch.interest;

import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.ProductContract;

/** 만기 도래 계약과 그 계약에 지급할 이자·세금. 원금은 계약의 가입금액이다. */
public record MaturedContractInterest(ProductContract contract, DepositInterest interest) {}
