package com.jbank.batch.interest;

import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.service.ContractTermsReader;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.stereotype.Component;

@Component
public class MaturedContractInterestItemProcessor
    implements ItemProcessor<ProductContract, MaturedContractInterest> {

  private final ContractTermsReader termsReader;

  public MaturedContractInterestItemProcessor(ContractTermsReader termsReader) {
    this.termsReader = termsReader;
  }

  @Override
  public MaturedContractInterest process(ProductContract contract) {
    if (contract.getStatus() != ContractStatus.ACTIVE) {
      return null;
    }
    return new MaturedContractInterest(
        contract, DepositInterest.atMaturity(contract, termsReader.termsOf(contract)));
  }
}
