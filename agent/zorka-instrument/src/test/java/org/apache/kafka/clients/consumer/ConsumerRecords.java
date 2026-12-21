package org.apache.kafka.clients.consumer;

import org.apache.kafka.common.TopicPartition;

import java.util.List;
import java.util.Map;

public class ConsumerRecords<K, V> implements Iterable<ConsumerRecord<K, V>> {

    private final Map<TopicPartition, List<ConsumerRecord<K, V>>> records;

    public ConsumerRecords(Map<TopicPartition, List<ConsumerRecord<K, V>>> records) {
        this.records = records;
    }

    public int count() {
        int count = 0;
        for (List<ConsumerRecord<K, V>> recs : this.records.values()) {
            count += recs.size();
        }
        return count;
    }

    @Override
    public java.util.Iterator<ConsumerRecord<K, V>> iterator() {
        List<ConsumerRecord<K, V>> all = new java.util.ArrayList<ConsumerRecord<K, V>>();
        for (List<ConsumerRecord<K, V>> recs : records.values()) {
            all.addAll(recs);
        }
        return all.iterator();
    }

    public boolean isEmpty() {
        return records.isEmpty();
    }
}
