package com.example.transaction.controller;

import com.example.transaction.dto.PaymentRequest;
import com.example.transaction.dto.PaymentResult;
import com.example.transaction.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @PostMapping
    public PaymentResult approve(@RequestBody PaymentRequest request) {
        return paymentService.approve(request);
    }

    @PostMapping("/{paymentId}/cancel")
    public void cancel(@PathVariable Long paymentId) {
        paymentService.cancel(paymentId);
    }
}
