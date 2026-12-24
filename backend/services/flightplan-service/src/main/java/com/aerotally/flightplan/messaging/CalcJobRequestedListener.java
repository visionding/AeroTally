package com.aerotally.flightplan.messaging;

import com.aerotally.flightplan.outbox.OutboxService;
import com.aerotally.flightplan.service.CalcJobWorker;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Deployed-profile consumer for calc-requested events.
 */
@Component
@Profile("!memory")
@RocketMQMessageListener(topic = OutboxService.TOPIC_CALC_REQUESTED,
        consumerGroup = "${aerotally.calc-job.consumer-group:at-flightplan-calc}")
public class CalcJobRequestedListener implements RocketMQListener<String> {

    private final CalcJobWorker worker;

    public CalcJobRequestedListener(CalcJobWorker worker) {
        this.worker = worker;
    }

    @Override
    public void onMessage(String message) {
        worker.handleMessage(message);
    }
}
